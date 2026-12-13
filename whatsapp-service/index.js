const express = require('express');
const { Client, LocalAuth, MessageMedia } = require('whatsapp-web.js');
const qrcode = require('qrcode-terminal');
const fs = require('fs');
const path = require('path');

const app = express();

app.use(express.json({ limit: '50mb' }));
app.use(express.urlencoded({ limit: '50mb', extended: true }));

let sendQueue = Promise.resolve();
function enqueueSend(taskFn) {
    const next = sendQueue.then(taskFn, taskFn);
    sendQueue = next.catch(() => { });
    return next;
}

const OWNER_PHONE_ENV = process.env.LAB_OWNER_WHATSAPP_NUMBER;

const client = new Client({
    authStrategy: new LocalAuth({
        dataPath: '/home/ubuntu/whatsapp-service/.wwebjs_auth'
    }),
    puppeteer: {
        headless: true,
        protocolTimeout: 300000,
        args: [
            '--no-sandbox',
            '--disable-setuid-sandbox',
            '--disable-dev-shm-usage',
            '--disable-accelerated-2d-canvas',
            '--no-first-run',
            '--no-zygote',
            '--disable-gpu',
            '--disable-extensions',
            '--disable-software-rasterizer',
            '--disk-cache-size=0',
            '--media-cache-size=0',
            '--aggressive-cache-discard'
        ]
    }
});

client.on('qr', (qr) => {
    console.log('--- SCAN THIS QR CODE WITH YOUR WHATSAPP APP ---');
    qrcode.generate(qr, { small: true });
});

client.on('ready', () => {
    console.log('WhatsApp Service is ready and authenticated!');
});

client.on('auth_failure', (msg) => {
    console.error('[WA AUTH FAILURE]', msg);
});

client.on('disconnected', (reason) => {
    console.error('[WA DISCONNECTED]', reason);
});

client.initialize().catch(err => {
    console.error('WhatsApp client initialization failed:', err);
});

function formatPhone(phone) {
    let cleaned = (phone || '').replace(/[^0-9]/g, '');
    if (cleaned.length === 10) {
        cleaned = '91' + cleaned;
    }
    return `${cleaned}@c.us`;
}

function cleanDomain(url) {
    return (url || '').replace(/^https?:\/\//, '').replace(/\/$/, '');
}

function normalizePdfList(body, bookingId) {
    const list = [];

    if (Array.isArray(body.pdfs)) {
        body.pdfs.forEach((item, idx) => {
            if (item && item.pdfBase64 && String(item.pdfBase64).trim().length > 50) {
                list.push({
                    pdfBase64: item.pdfBase64,
                    fileName: item.fileName || `Report_${bookingId}_${idx + 1}.pdf`
                });
            }
        });
    }

    if (list.length === 0 && body.pdfBase64 && String(body.pdfBase64).trim().length > 50) {
        list.push({
            pdfBase64: body.pdfBase64,
            fileName: body.fileName || `Report_${bookingId}.pdf`
        });
    }

    return list;
}

// -------------------------------------------------------------
// 1. OTP Verification
// -------------------------------------------------------------
app.post('/api/whatsapp/send-otp', async (req, res) => {
    const { patientPhone, otp } = req.body;
    if (!patientPhone || !otp) {
        return res.status(400).json({ success: false, error: 'patientPhone and otp are required' });
    }

    const patientJid = formatPhone(patientPhone);
    const otpMessage =
`*Thyronex Health Care:* Your login OTP is *${otp}*.
Valid for 2 minutes. Please do not share this code with anyone.`;

    console.log(`[OTP REQUEST] phone=${patientPhone} jid=${patientJid}`);

    try {
        await enqueueSend(() => client.sendMessage(patientJid, otpMessage));
        console.log(`[OTP SENT] jid=${patientJid}`);
        return res.status(200).json({ success: true, message: 'OTP sent' });
    } catch (err) {
        console.error(`[OTP ERROR] jid=${patientJid}`, err);
        return res.status(500).json({ success: false, error: err.message });
    }
});

// -------------------------------------------------------------
// 2. Confirm Booking (Patient + Lab Owner)
// -------------------------------------------------------------
app.post('/api/whatsapp/send-booking', async (req, res) => {
    const {
        bookingId,
        patientName,
        patientNames,
        patientList: reqPatientList,
        patients,
        patientPhone,
        patientEmail,
        packageName,
        schedule,
        address,
        patientCount,
        ownerPhone,
        contactPhone,
        websiteUrl
    } = req.body;

    if (!patientPhone) {
        return res.status(400).json({ success: false, error: 'Patient phone is required' });
    }

    const patientJid = formatPhone(patientPhone);
    const resolvedOwnerPhone = ownerPhone || OWNER_PHONE_ENV;
    const ownerJid = formatPhone(resolvedOwnerPhone);

    const parsedPatients = [];
    const sourcePatients = reqPatientList || patientNames || patients || patientName;
    if (Array.isArray(sourcePatients)) {
        for (const p of sourcePatients.slice(0, 6)) {
            const name = typeof p === 'string' ? p.trim() : (p?.name || p?.patientName || '').trim();
            if (name) parsedPatients.push(name);
        }
    } else if (typeof sourcePatients === 'string' && sourcePatients.trim()) {
        for (const name of sourcePatients.split(/[\n,]+/).map(s => s.trim()).filter(Boolean).slice(0, 6)) {
            parsedPatients.push(name);
        }
    }

    const formattedPatients = parsedPatients.length > 1
        ? '\n' + parsedPatients.map((name, idx) => `   ${idx + 1}. ${name}`).join('\n')
        : (parsedPatients[0] || 'Valued Customer');

    const domain = cleanDomain(websiteUrl);
    const contactLine = contactPhone
        ? `For assistance, visit ${domain} or call ${contactPhone}`
        : `For assistance, visit ${domain}`;

    const messageText =
`*Thyronex Health Care*
_Where Accuracy Meets Care_
----------------------------
*Booking Confirmed*

Hello${parsedPatients[0] ? ` ${parsedPatients[0]}` : ''},
Thank you for choosing Thyronex Health Care. Your free doorstep sample collection booking has been confirmed.

*Booking ID:* ${bookingId}
*Package:* ${packageName || 'Diagnostic Health Package'}
*Scheduled Slot:* ${schedule || 'Scheduled'}
Our qualified team will visit your address during the scheduled time slot.
----------------------------
${contactLine}`;

    const ownerText =
`*Thyronex Health Care - New Booking Alert*
----------------------------
*Booking ID:* ${bookingId}
*Patient(s):* ${formattedPatients}
*Package:* ${packageName || 'Diagnostic Health Package'}
*Scheduled Slot:* ${schedule || 'Scheduled'}
*Patients Count:* ${patientCount || 1}
*Collection Address:* ${address || 'N/A'}
*Patient Phone:* ${patientPhone}
*Patient Email:* ${patientEmail || 'N/A'}
----------------------------
Please assign a phlebotomist for doorstep collection.`;

    try {
        await enqueueSend(() => client.sendMessage(patientJid, messageText));
        console.log(`[BOOKING SENT] patient=${patientJid} bookingId=${bookingId}`);

        if (resolvedOwnerPhone) {
            await enqueueSend(() => client.sendMessage(ownerJid, ownerText));
            console.log(`[BOOKING ALERT SENT] owner=${ownerJid} bookingId=${bookingId}`);
        }

        return res.status(200).json({ success: true, message: 'Booking sent' });
    } catch (err) {
        console.error(`[BOOKING ERROR] bookingId=${bookingId}`, err);
        return res.status(500).json({ success: false, error: err.message });
    }
});

// -------------------------------------------------------------
// 3. Complete Test Endpoint (Attaches 1 or more PDF files directly)
// -------------------------------------------------------------
app.post('/api/whatsapp/send-completion', async (req, res) => {
    const {
        bookingId,
        patientName,
        patientPhone,
        packageName,
        schedule,
        contactPhone,
        businessEmail,
        websiteUrl
    } = req.body;

    const pdfList = normalizePdfList(req.body, bookingId);

    console.log(`[LOG] Received WhatsApp completion request for Booking ID ${bookingId} (PDF count: ${pdfList.length})`);

    if (!patientPhone) {
        return res.status(400).json({ success: false, error: 'Patient phone is required' });
    }

    const patientJid = formatPhone(patientPhone);
    const domain = cleanDomain(websiteUrl);

    const supportFooter = [
        domain ? `Visit: ${domain}` : null,
        contactPhone ? `Call: ${contactPhone}` : null,
        businessEmail ? `Email: ${businessEmail}` : null
    ].filter(Boolean).join('\n');

    const captionText =
`*Thyronex Health Care*
_Where Accuracy Meets Care_
----------------------------
*Diagnostic Report Ready*

Hello${patientName ? ` ${patientName}` : ''},
Thank you for choosing Thyronex Health Care. Your diagnostic test report${pdfList.length > 1 ? 's are' : ' is'} ready and attached above.

*Booking ID:* ${bookingId}
*Package:* ${packageName || 'Diagnostic Health Package'}
*Schedule:* ${schedule || 'Recent'}

You can also view and download your report${pdfList.length > 1 ? 's' : ''} anytime under *My Bookings* on ${domain}.

Take Care,
*Team Thyronex Health Care*
----------------------------
${supportFooter}`;

    const tempFiles = [];
    try {
        if (pdfList.length > 0) {
            for (let i = 0; i < pdfList.length; i++) {
                const { pdfBase64, fileName } = pdfList[i];
                const cleanBase64 = pdfBase64.includes('base64,')
                    ? pdfBase64.split('base64,')[1].replace(/\s/g, '')
                    : pdfBase64.replace(/\s/g, '');

                const tempFilePath = path.join('/tmp', `Thyronex_Report_${bookingId}_${i + 1}_${Date.now()}.pdf`);
                tempFiles.push(tempFilePath);

                // 1. Write the clean binary buffer to a temp file on disk
                fs.writeFileSync(tempFilePath, Buffer.from(cleanBase64, 'base64'));

                // 2. Ensure WhatsApp Web browser context doesn't crash on memoize
                if (client.pupPage) {
                    await client.pupPage.evaluate(() => {
                        if (window.WWebJS && !window.WWebJS.__memoizeFixed) {
                            const originalSendMessage = window.WWebJS.sendMessage;
                            window.WWebJS.sendMessage = async function(chat, content, options = {}) {
                                const res = await originalSendMessage.apply(this, arguments);
                                return res;
                            };
                            window.WWebJS.__memoizeFixed = true;
                        }
                    }).catch(() => { });
                }

                // 3. Load media from the disk file
                const media = MessageMedia.fromFilePath(tempFilePath);
                media.filename = fileName;

                // 4. Attach main caption on the first PDF; keep subsequent PDFs clean/brief
                const sendOptions = i === 0
                    ? { caption: captionText, sendMediaAsDocument: true }
                    : { caption: `Thyronex Health Care - Report ${i + 1} of ${pdfList.length} (Booking ID ${bookingId})`, sendMediaAsDocument: true };

                await enqueueSend(() => client.sendMessage(patientJid, media, sendOptions));
                console.log(`[SUCCESS] PDF ${i + 1}/${pdfList.length} (${fileName}) sent to: ${patientJid}`);
            }
        } else {
            // Text-only fallback if no PDF was provided
            await enqueueSend(() => client.sendMessage(patientJid, captionText));
            console.log(`[LOG] Sent text notification to: ${patientJid}`);
        }

        return res.status(200).json({
            success: true,
            pdfsSent: pdfList.length,
            message: 'WhatsApp report notification dispatched successfully'
        });
    } catch (err) {
        console.error('[ERROR] Failed to send WhatsApp PDF document:', err);
        return res.status(500).json({ success: false, error: err.message });
    } finally {
        for (const tempFilePath of tempFiles) {
            if (tempFilePath && fs.existsSync(tempFilePath)) {
                try {
                    fs.unlinkSync(tempFilePath);
                } catch (cleanupErr) {
                    // Ignore cleanup error
                }
            }
        }
    }
});

const PORT = process.env.PORT || 3000;
app.listen(PORT, () => console.log(`WhatsApp node service running on port ${PORT}`));