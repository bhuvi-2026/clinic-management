package com.healthapp.doctor_booking.service;

import java.util.Base64;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.healthapp.doctor_booking.model.LabBooking;

import jakarta.mail.internet.MimeMessage;

@Service
public class EmailService {

    @Autowired(required = false)
    private JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Value("${lab.owner.email}")
    private String defaultOwnerEmail;

    @Value("${website.url}")
    private String websiteUrl;

    @Value("${business.email}")
    private String businessEmail;

    @Value("${lab.contact.phone:}")
    private String contactPhone;

    @Value("${app.email.logo.url}")
    private String logoUrl;

    @Value("${app.email.family.img:https://images.unsplash.com/photo-1511895426328-dc8714191300?auto=format&fit=crop&w=600&q=80}")
    private String familyBannerImg;

    @Value("${app.email.lab.img:https://images.unsplash.com/photo-1579154204601-01588f351e67?auto=format&fit=crop&w=800&q=80}")
    private String labPhotoImg;

    @Value("${app.email.doctor.img:https://images.unsplash.com/photo-1612349317150-e413f6a5b16d?auto=format&fit=crop&w=400&q=80}")
    private String doctorPhotoImg;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@(.+)$");

    public boolean isValidEmail(String email) {
        return email != null && !email.trim().isEmpty() && EMAIL_PATTERN.matcher(email.trim()).matches();
    }

    private String cleanDomain() {
        return websiteUrl.replaceFirst("^https?://", "").replaceAll("/$", "");
    }

    private String safeText(String value, String fallback) {
        return (value != null && !value.trim().isEmpty()) ? value.trim() : fallback;
    }

    // 1. Notification to Lab Owner when a new test is booked
   // 1. Notification to Lab Owner when a new test is booked
    public void sendLabBookingNotificationToOwner(String ownerEmail, LabBooking details) {
        String recipient = isValidEmail(ownerEmail) ? ownerEmail.trim() : defaultOwnerEmail;
        if (!isValidEmail(recipient)) {
            return;
        }
        try {
            if (mailSender == null) return;

            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");

            helper.setFrom(fromEmail);
            helper.setTo(recipient);
            helper.setSubject("New Lab Test Booked: " + safeText(details.getPackageName(), "Diagnostic Package")
                    + " (Booking ID " + details.getId() + ")");

            String htmlBody = buildOwnerNotificationHtml(
                    String.valueOf(details.getId()),
                    safeText(details.getPatientName(), "N/A"),
                    safeText(details.getPackageName(), "N/A"),
                    safeText(details.getSchedule(), "N/A"),
                    String.valueOf(details.getPatientCount()),
                    safeText(details.getAddress(), "N/A"),
                    safeText(details.getPatientPhone(), "N/A"),
                    safeText(details.getEmail(), "N/A")
            );

            helper.setText(htmlBody, true);
            mailSender.send(mimeMessage);
            System.out.println("Notification email successfully sent to lab owner: " + recipient);
        } catch (Exception e) {
            System.err.println("Booking Notification Email error: " + e.getMessage());
        }
    }
    // 2. Booking confirmation to Patient
    public void sendLabBookingConfirmationToUser(LabBooking details) {
        if (!isValidEmail(details.getEmail())) {
            return;
        }
        try {
            if (mailSender == null) return;

            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");

            helper.setFrom(fromEmail);
            helper.setTo(details.getEmail().trim());
            helper.setSubject("Thyronex Health Care - Booking Confirmed! (ID " + details.getId() + ")");

            String htmlBody = buildBookingConfirmationHtml(
                    safeText(details.getPatientName(), "Valued Customer"),
                    String.valueOf(details.getId()),
                    safeText(details.getPackageName(), "Diagnostic Package"),
                    safeText(details.getSchedule(), "Scheduled Slot"),
                    String.valueOf(details.getPatientCount()),
                    details.isHardcopy() ? "Yes" : "No",
                    safeText(details.getAddress(), "Registered Address"),
                    safeText(details.getPatientPhone(), "N/A")
            );

            helper.setText(htmlBody, true);
            mailSender.send(mimeMessage);
            System.out.println("Confirmation email sent to patient: " + details.getEmail());
        } catch (Exception e) {
            System.err.println("Failed to send booking confirmation email to patient: " + e.getMessage());
        }
    }

    // 3. Send Completed Report PDF(s) to Patient (Metropolis-style layout aligned to Thyronex Health Care theme)
    public void sendTestCompletionWithPdf(LabBooking details, String pdfBase64) {
        if (!isValidEmail(details.getEmail())) {
            System.out.println("[INFO] Skipped sending Email PDF: No valid email provided for Booking ID " + details.getId());
            return;
        }

        try {
            if (mailSender == null) return;

            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");

            helper.setFrom(fromEmail);
            helper.setTo(details.getEmail().trim());
            helper.setSubject("Patient Report | Thyronex Health Care (Booking ID " + details.getId() + ")");

            String htmlBody = buildReportEmailHtml(
                    safeText(details.getPatientName(), "Valued Customer"),
                    String.valueOf(details.getId()),
                    safeText(details.getPackageName(), "Diagnostic Package"),
                    safeText(details.getSchedule(), "Recent Booking")
            );

            helper.setText(htmlBody, true);

            // Multi-patient reports attachment using Jackson ObjectMapper
          // Attach uploaded PDF(s) using the exact original fileName from Admin upload
            boolean hasAttached = false;
            String rootFileName = null;

            if (details.getReportData() != null && !details.getReportData().trim().isEmpty()) {
                try {
                    JsonNode rootNode = objectMapper.readTree(details.getReportData());

                    if (rootNode.has("fileName") && !rootNode.get("fileName").isNull()) {
                        rootFileName = rootNode.get("fileName").asText().trim();
                    }

                    if (rootNode.has("reports") && rootNode.get("reports").isArray()) {
                        for (JsonNode repNode : rootNode.get("reports")) {
                            String b64 = repNode.has("pdfBase64") ? repNode.get("pdfBase64").asText() : "";
                            String uploadedName = (repNode.has("fileName") && !repNode.get("fileName").isNull()
                                    && !repNode.get("fileName").asText().trim().isEmpty())
                                    ? repNode.get("fileName").asText().trim()
                                    : "Report.pdf";

                            if (b64.contains("base64,")) {
                                byte[] bytes = Base64.getDecoder().decode(b64.split("base64,")[1].trim());
                                helper.addAttachment(uploadedName, new ByteArrayResource(bytes));
                                hasAttached = true;
                            }
                        }
                    }
                } catch (Exception ex) {
                    System.err.println("[EMAIL WARNING] Could not parse multi-report JSON: " + ex.getMessage());
                }
            }

            // Fallback to single base64 if not multi-attached
            if (!hasAttached && pdfBase64 != null && pdfBase64.contains("base64,")) {
                byte[] pdfBytes = Base64.getDecoder().decode(pdfBase64.split("base64,")[1].trim());
                String fallbackName = (rootFileName != null && !rootFileName.isEmpty()) ? rootFileName : "Report.pdf";
                helper.addAttachment(fallbackName, new ByteArrayResource(pdfBytes));
            }
            mailSender.send(mimeMessage);
            System.out.println("[SUCCESS] Diagnostic Softcopy PDF email sent to: " + details.getEmail());
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to send diagnostic report email: " + e.getMessage());
        }
    }

    // 4. Test Completion Simple Notification (Optional)
    public void sendTestCompletionEmail(LabBooking details) {
        if (!isValidEmail(details.getEmail())) {
            return;
        }
        try {
            if (mailSender == null) return;

            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");

            helper.setFrom(fromEmail);
            helper.setTo(details.getEmail().trim());
            helper.setSubject("Test Completed | Thyronex Health Care (Booking ID " + details.getId() + ")");

            String htmlBody = buildTestCompletionHtml(
                    safeText(details.getPatientName(), "Valued Customer"),
                    String.valueOf(details.getId()),
                    safeText(details.getPackageName(), "Diagnostic Package"),
                    safeText(details.getSchedule(), "Scheduled Slot")
            );

            helper.setText(htmlBody, true);
            mailSender.send(mimeMessage);
            System.out.println("Test completion email sent to patient: " + details.getEmail());
        } catch (Exception e) {
            System.err.println("Failed to send test completion email to patient: " + e.getMessage());
        }
    }

    // =========================================================================
    // HTML EMAIL TEMPLATES (No Emojis, No '#' in text, Thyronex Health Care Theme)
    // =========================================================================

    private String buildOwnerNotificationHtml(
            String bookingId,
            String patientName,
            String packageName,
            String scheduleDate,
            String patientCount,
            String address,
            String patientPhone,
            String patientEmail
    ) {
        String domain = cleanDomain();
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>New Lab Test Booked | Thyronex Health Care</title>
            </head>
            <body style="margin:0; padding:0; background-color:#f4f7f8; font-family:Arial, Helvetica, sans-serif; color:#1e293b;">
              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#f4f7f8; padding:18px 10px;">
                <tr>
                  <td align="center">
                    <table role="presentation" width="600" cellspacing="0" cellpadding="0" border="0" style="max-width:600px; width:100%%; background-color:#ffffff; border:1px solid #e2e8f0; border-radius:12px; overflow:hidden;">

                      <!-- Header -->
                      <tr>
                        <td style="padding:20px 24px 10px 24px;">
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0">
                            <tr>
                              <td align="left" valign="bottom" style="padding-bottom:6px;">
                              </td>
                              <td align="right" valign="middle">
                                <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="background:linear-gradient(135deg, #1a5f6e 0%%, #0e3e49 100%%); background-color:#1a5f6e; border-radius:10px;">
                                  <tr>
                                    <td style="padding:7px 8px 7px 10px;" valign="middle">
                                      <img src="%s" width="32" height="32" alt="Thyronex Health Care" style="display:block; border-radius:8px;" />
                                    </td>
                                    <td style="padding:7px 14px 7px 2px; text-align:left;" valign="middle">
                                      <div style="font-size:15px; font-weight:800; color:#ffffff; line-height:1.1;">Thyronex Health Care</div>
                                      <div style="font-size:9px; color:#ccfbf1; margin-top:2px;">Where Accuracy Meets Care</div>
                                    </td>
                                  </tr>
                                </table>
                              </td>
                            </tr>
                          </table>
                          <div style="height:2.5px; background-color:#1a5f6e; margin-top:10px; border-radius:2px;"></div>
                        </td>
                      </tr>

                      <!-- Body -->
                      <tr>
                        <td style="padding:14px 24px 20px 24px; font-size:14px; line-height:1.65;">
                          <p style="margin:0 0 14px 0; font-size:16px; font-weight:bold; color:#1a5f6e;">Hello Thyronex Team,</p>
                          <p style="margin:0 0 16px 0;">
                            A new home sample collection booking has been received. Please find the booking details below:
                          </p>

                          <!-- Booking Summary Table -->
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="8" border="0" style="background-color:#f0fdf9; border:1px solid #ccfbf1; border-radius:8px; font-size:13px; margin-bottom:16px;">
                            <tr>
                              <td width="38%%" style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Booking ID</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Patient Name(s)</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Package</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Scheduled Slot</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Patients Count</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Collection Address</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Patient Phone</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a;">Patient Email</td>
                              <td style="color:#1e293b;">%s</td>
                            </tr>
                          </table>

                          <p style="margin:0;">
                            Regards,<br />
                            <strong style="color:#1a5f6e;">Thyronex Health Care</strong>
                          </p>
                        </td>
                      </tr>

                      <!-- Footer -->
                      <tr>
                        <td align="center" style="background-color:#1a5f6e; color:#ffffff; padding:10px 16px; font-size:13px; font-weight:bold;">
                          We are Thyronex Health Care - Your Diagnostic Partner (Powered by Thyrocare)
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="padding:12px 20px; background-color:#ffffff; font-size:12px; color:#334155;">
                          Visit us at <a href="%s" style="color:#1a5f6e; font-weight:bold; text-decoration:underline;">%s</a> or call <strong>%s</strong>
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="background-color:#0f172a; color:#cbd5e1; padding:10px 16px; font-size:11px;">
                          Copyright &copy; 2026 Thyronex Health Care. All Rights Reserved.
                        </td>
                      </tr>

                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """.formatted(
                logoUrl,
                bookingId, patientName, packageName, scheduleDate, patientCount, address, patientPhone, patientEmail,
                websiteUrl, domain,"+91 " + contactPhone
            );
    }

    private String buildReportEmailHtml(String patientName, String bookingId, String packageName, String scheduleDate) {
        String domain = cleanDomain();
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>Patient Report | Thyronex Health Care</title>
            </head>
            <body style="margin:0; padding:0; background-color:#f4f7f8; font-family:Arial, Helvetica, sans-serif; color:#1e293b;">
              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#f4f7f8; padding:18px 10px;">
                <tr>
                  <td align="center">

                    <!-- MAIN 600px CONTAINER -->
                    <table role="presentation" width="600" cellspacing="0" cellpadding="0" border="0" style="max-width:600px; width:100%%; background-color:#ffffff; border:1px solid #e2e8f0; border-radius:12px; overflow:hidden;">

                      <!-- 1. TOP HEADER BAR -->
                      <tr>
                        <td style="padding:20px 24px 10px 24px;">
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0">
                            <tr>
                              <td align="left" valign="bottom" style="padding-bottom:6px;">
                              </td>
                              <td align="right" valign="middle">
                                <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="background:linear-gradient(135deg, #1a5f6e 0%%, #0e3e49 100%%); background-color:#1a5f6e; border-radius:10px;">
                                  <tr>
                                    <td style="padding:7px 8px 7px 10px;" valign="middle">
                                      <img src="%s" width="32" height="32" alt="Thyronex Health Care" style="display:block; border-radius:8px;" />
                                    </td>
                                    <td style="padding:7px 14px 7px 2px; text-align:left;" valign="middle">
                                      <div style="font-size:15px; font-weight:800; color:#ffffff; letter-spacing:0.2px; line-height:1.1;">Thyronex Health Care</div>
                                      <div style="font-size:9px; color:#ccfbf1; letter-spacing:0.3px; margin-top:2px;">Where Accuracy Meets Care</div>
                                    </td>
                                  </tr>
                                </table>
                              </td>
                            </tr>
                          </table>
                          <div style="height:2.5px; background-color:#1a5f6e; margin-top:10px; border-radius:2px;"></div>
                        </td>
                      </tr>

                      <!-- 2. MAIN REPORT MESSAGE -->
                      <tr>
                        <td style="padding:12px 24px 20px 24px; font-size:14px; line-height:1.65; color:#1e293b;">
                          <p style="margin:0 0 14px 0; font-size:16px; font-weight:bold; color:#1a5f6e;">Hello %s,</p>

                          <p style="margin:0 0 14px 0;">
                            Thank you for choosing <strong>Thyronex Health Care</strong>. We hope you had a smooth and comfortable experience.
                          </p>

                          <p style="margin:0 0 14px 0;">
                            Please find attached the test report(s) for <strong>Booking ID %s</strong> (<strong>%s</strong>) registered on <strong>%s</strong>.
                          </p>

                          <p style="margin:0 0 14px 0;">
                            For your future diagnostic needs, our qualified team are always ready to provide <strong>doorstep free sample collection</strong> with sterile, temperature-controlled logistics.
                          </p>

                          <p style="margin:0 0 14px 0;">
                            To book another test,
                            <a href="%s" style="color:#1a5f6e; font-weight:bold; text-decoration:underline;">click here</a>
                            or call us at <strong>%s</strong>.
                          </p>

                          <p style="margin:0 0 18px 0;">
                            Your opinion is really important for us to improve our services. Please share your valuable feedback at
                            <a href="mailto:%s" style="color:#1a5f6e; font-weight:bold; text-decoration:underline;">%s</a>.
                          </p>

                          <p style="margin:0;">
                            Take Care,<br />
                            <strong style="color:#1a5f6e;">Team Thyronex Health Care</strong>
                          </p>
                        </td>
                      </tr>

                      <!-- 3. PROMO BANNER (2-Column Split) -->
                      <tr>
                        <td style="padding:0 24px 22px 24px;">
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#0f172a; border-radius:14px; overflow:hidden;">
                            <tr>
                              <td width="55%%" valign="middle" style="background:linear-gradient(135deg, #1a5f6e 0%%, #0e3e49 100%%); background-color:#1a5f6e; padding:22px 18px 22px 20px; color:#ffffff;">
                                <div style="display:inline-block; background-color:#f97316; color:#ffffff; font-size:10px; font-weight:bold; text-transform:uppercase; letter-spacing:0.6px; padding:4px 10px; border-radius:20px; margin-bottom:10px;">
                                  Preventive Checkups
                                </div>
                                <div style="font-size:20px; font-weight:800; line-height:1.2; margin-bottom:8px; color:#ffffff;">
                                  Prioritize your family's health!
                                </div>
                                <div style="font-size:13px; color:#dcf3f4; line-height:1.4; margin-bottom:14px;">
                                  Get up to <strong>50%% off</strong> on Full Body, Heart, Diabetic &amp; Thyroid packages.
                                </div>
                                <a href="%s" style="display:inline-block; background-color:#ffffff; color:#1a5f6e; font-size:12px; font-weight:bold; text-decoration:none; padding:8px 16px; border-radius:20px;">
                                  Book Now
                                </a>
                              </td>
                              <td width="45%%" valign="middle" style="padding:0; background-color:#0e3e49;">
                                <img src="%s" width="250" alt="Prioritize Your Family Health" style="display:block; width:100%%; height:210px; object-fit:cover;" />
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <!-- 4. MINT-TEAL LAB + 3 BADGES + EXPERTISE SECTION -->
                      <tr>
                        <td style="padding:22px 24px 0 24px; background-color:#f0fdf9; border-top:1.5px solid #ccfbf1;">

                          <!-- Rounded Lab Showcase Image -->
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="margin-bottom:22px;">
                            <tr>
                              <td align="center">
                                <img src="%s" width="520" alt="Thyronex Health Care Automated Diagnostic Lab" style="display:block; width:100%%; max-width:520px; height:175px; object-fit:cover; border-radius:16px; border:2px solid #ffffff;" />
                              </td>
                            </tr>
                          </table>

                          <!-- 3 Circular Quality Badges (Clean Text Monograms, No Emojis) -->
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="margin-bottom:24px;">
                            <tr>
                              <td width="33.33%%" align="center" valign="top" style="padding:6px;">
                                <div style="width:54px; height:54px; line-height:54px; border-radius:50%%; background-color:#ffffff; border:2px solid #1a5f6e; color:#1a5f6e; font-size:12px; font-weight:800; letter-spacing:0.4px; margin:0 auto 10px auto;">
                                  NABL
                                </div>
                                <div style="font-size:12px; font-weight:bold; color:#0f172a; line-height:1.4;">
                                  CAP &amp; NABL<br />Certified Labs
                                </div>
                              </td>
                              <td width="33.33%%" align="center" valign="top" style="padding:6px;">
                                <div style="width:54px; height:54px; line-height:54px; border-radius:50%%; background-color:#ffffff; border:2px solid #1a5f6e; color:#1a5f6e; font-size:12px; font-weight:800; letter-spacing:0.3px; margin:0 auto 10px auto;">
                                  10-15H
                                </div>
                                <div style="font-size:12px; font-weight:bold; color:#0f172a; line-height:1.4;">
                                  98%% Reports Within<br />10 to 15 Hours
                                </div>
                              </td>
                              <td width="33.33%%" align="center" valign="top" style="padding:6px;">
                                <div style="width:54px; height:54px; line-height:54px; border-radius:50%%; background-color:#ffffff; border:2px solid #1a5f6e; color:#1a5f6e; font-size:12px; font-weight:800; letter-spacing:0.3px; margin:0 auto 10px auto;">
                                  HOME
                                </div>
                                <div style="font-size:12px; font-weight:bold; color:#0f172a; line-height:1.4;">
                                  Blood Test at Home<br />by Expert<br />Phlebotomists
                                </div>
                              </td>
                            </tr>
                          </table>

                          <!-- Centered Stacked Expertise Badge -->
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="margin-bottom:18px;">
                            <tr>
                              <td align="center">
                                <div style="display:inline-block; background-color:#1a5f6e; color:#ffffff; padding:8px 18px; border-radius:8px; text-align:center;">
                                  <div style="font-size:13px; font-weight:800; letter-spacing:0.4px;">Thyronex Health Care</div>
                                  <div style="font-size:12px; color:#99f6e4; font-weight:600; margin-top:2px;">Expertise</div>
                                </div>
                              </td>
                            </tr>
                          </table>

                          <!-- 2-Column Expertise Bullets + Pathologist Photo -->
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0">
                            <tr>
                              <td width="60%%" valign="middle" style="padding:0 12px 20px 0; font-size:13px; color:#1e293b; line-height:1.6;">
                                <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0">
                                  <tr>
                                    <td valign="top" width="16" style="color:#1a5f6e; font-weight:bold; padding-bottom:10px;">-</td>
                                    <td style="padding-bottom:10px;"><strong>1,200+ Tests &amp; Profiles</strong> powered by Thyrocare</td>
                                  </tr>
                                  <tr>
                                    <td valign="top" width="16" style="color:#1a5f6e; font-weight:bold; padding-bottom:10px;">-</td>
                                    <td style="padding-bottom:10px;"><strong>100%% NABL &amp; CAP</strong> Automated Robotic Labs</td>
                                  </tr>
                                  <tr>
                                    <td valign="top" width="16" style="color:#1a5f6e; font-weight:bold; padding-bottom:10px;">-</td>
                                    <td style="padding-bottom:10px;"><strong>MD Pathologist Verified</strong> &amp; 2X Re-Checked Abnormals</td>
                                  </tr>
                                  <tr>
                                    <td valign="top" width="16" style="color:#1a5f6e; font-weight:bold;">-</td>
                                    <td><strong>Trusted by Leading Doctors</strong> &amp; Hospitals</td>
                                  </tr>
                                </table>
                              </td>
                              <td width="40%%" align="right" valign="bottom" style="padding:0;">
                                <img src="%s" width="195" alt="Thyronex Health Care Clinical Expert" style="display:block; width:100%%; max-width:195px; height:190px; object-fit:cover; border-radius:12px 12px 0 0;" />
                              </td>
                            </tr>
                          </table>

                        </td>
                      </tr>

                      <!-- 5. TAGLINE & FULL-WIDTH BRAND BAR -->
                      <tr>
                        <td align="center" style="padding:20px 20px 14px 20px; background-color:#ffffff; border-top:1.5px solid #ccfbf1;">
                          <div style="font-size:15px; font-weight:800; color:#1a5f6e; letter-spacing:1.1px;">
                            WHERE ACCURACY MEETS CARE. TEST ASSURED.
                          </div>
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="background-color:#1a5f6e; color:#ffffff; padding:11px 16px; font-size:13px; font-weight:bold;">
                          We are Thyronex Health Care - Your Diagnostic Partner (Powered by Thyrocare)
                        </td>
                      </tr>

                      <!-- 6. FOLLOW US + CONTACT + COPYRIGHT -->
                      <tr>
                        <td align="center" style="padding:16px 20px 10px 20px; background-color:#ffffff;">
                          <div style="font-size:11px; font-weight:bold; color:#475569; margin-bottom:10px;">Follow Us</div>
                          <table role="presentation" cellspacing="0" cellpadding="0" border="0">
                            <tr>
                              <td style="padding:0 5px;">
                                <a href="%s" style="display:inline-block; width:28px; height:28px; line-height:28px; text-align:center; border-radius:50%%; background-color:#e65a65; color:#ffffff; font-size:11px; font-weight:bold; text-decoration:none;">ig</a>
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <tr>
                        <td align="center" style="padding:6px 20px 16px 20px; background-color:#ffffff; font-size:12px; color:#334155;">
                          For more details visit us at
                          <a href="%s" style="color:#1a5f6e; font-weight:bold; text-decoration:underline;">%s</a>
                          or call <strong>%s</strong>
                        </td>
                      </tr>

                      <tr>
                        <td align="center" style="background-color:#0f172a; color:#cbd5e1; padding:11px 16px; font-size:11px;">
                          Copyright &copy; 2026 Thyronex Health Care. All Rights Reserved.
                        </td>
                      </tr>

                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """.formatted(
              logoUrl,
              patientName,
              bookingId, packageName, scheduleDate,
              websiteUrl, "+91 " + contactPhone,
              businessEmail, businessEmail,
              websiteUrl, familyBannerImg,
              labPhotoImg,
              doctorPhotoImg,
              websiteUrl, websiteUrl, websiteUrl,
              websiteUrl, domain, "+91 " + contactPhone
          );
    }

    private String buildBookingConfirmationHtml(
            String patientName,
            String bookingId,
            String packageName,
            String scheduleDate,
            String patientCount,
            String hardcopy,
            String address,
            String phone
    ) {
        String domain = cleanDomain();
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>Booking Confirmed | Thyronex Health Care</title>
            </head>
            <body style="margin:0; padding:0; background-color:#f4f7f8; font-family:Arial, Helvetica, sans-serif; color:#1e293b;">
              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#f4f7f8; padding:18px 10px;">
                <tr>
                  <td align="center">
                    <table role="presentation" width="600" cellspacing="0" cellpadding="0" border="0" style="max-width:600px; width:100%%; background-color:#ffffff; border:1px solid #e2e8f0; border-radius:12px; overflow:hidden;">

                      <!-- Header -->
                      <tr>
                        <td style="padding:20px 24px 10px 24px;">
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0">
                            <tr>
                              <td align="left" valign="bottom" style="padding-bottom:6px;">
                              </td>
                              <td align="right" valign="middle">
                                <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="background:linear-gradient(135deg, #1a5f6e 0%%, #0e3e49 100%%); background-color:#1a5f6e; border-radius:10px;">
                                  <tr>
                                    <td style="padding:7px 8px 7px 10px;" valign="middle">
                                      <img src="%s" width="32" height="32" alt="Thyronex Health Care" style="display:block; border-radius:8px;" />
                                    </td>
                                    <td style="padding:7px 14px 7px 2px; text-align:left;" valign="middle">
                                      <div style="font-size:15px; font-weight:800; color:#ffffff; line-height:1.1;">Thyronex Health Care</div>
                                      <div style="font-size:9px; color:#ccfbf1; margin-top:2px;">Where Accuracy Meets Care</div>
                                    </td>
                                  </tr>
                                </table>
                              </td>
                            </tr>
                          </table>
                          <div style="height:2.5px; background-color:#1a5f6e; margin-top:10px; border-radius:2px;"></div>
                        </td>
                      </tr>

                      <!-- Body -->
                      <tr>
                        <td style="padding:14px 24px 20px 24px; font-size:14px; line-height:1.65;">
                          <p style="margin:0 0 14px 0; font-size:16px; font-weight:bold; color:#1a5f6e;">Hello %s,</p>
                          <p style="margin:0 0 16px 0;">
                            Thank you for choosing <strong>Thyronex Health Care</strong>. Your home sample collection booking has been confirmed.
                          </p>

                          <!-- Booking Summary Table -->
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="8" border="0" style="background-color:#f0fdf9; border:1px solid #ccfbf1; border-radius:8px; font-size:13px; margin-bottom:16px;">
                            <tr>
                              <td width="38%%" style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Booking ID</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Package</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Scheduled Slot</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Patients Count</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Collection Address</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a;">Contact Phone</td>
                              <td style="color:#1e293b;">%s</td>
                            </tr>
                          </table>

                          <p style="margin:0 0 14px 0;">
                            Our qualified phlebotomist will arrive at your address during the scheduled time slot. If you need to reschedule or have any questions, please call us at <strong>%s</strong>.
                          </p>

                          <p style="margin:0;">
                            Take Care,<br />
                            <strong style="color:#1a5f6e;">Team Thyronex Health Care</strong>
                          </p>
                        </td>
                      </tr>

                      <!-- Footer -->
                      <tr>
                        <td align="center" style="background-color:#1a5f6e; color:#ffffff; padding:10px 16px; font-size:13px; font-weight:bold;">
                          We are Thyronex Health Care - Your Diagnostic Partner (Powered by Thyrocare)
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="padding:12px 20px; background-color:#ffffff; font-size:12px; color:#334155;">
                          Visit us at <a href="%s" style="color:#1a5f6e; font-weight:bold; text-decoration:underline;">%s</a> or call <strong>%s</strong>
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="background-color:#0f172a; color:#cbd5e1; padding:10px 16px; font-size:11px;">
                          Copyright &copy; 2026 Thyronex Health Care. All Rights Reserved.
                        </td>
                      </tr>

                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """.formatted(
              logoUrl,
              patientName,
              bookingId, packageName, scheduleDate, patientCount, address, phone,
              "+91 " + contactPhone,
              websiteUrl, domain, "+91 " + contactPhone
          );
    }

    private String buildTestCompletionHtml(String patientName, String bookingId, String packageName, String scheduleDate) {
        String domain = cleanDomain();
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>Test Completed | Thyronex Health Care</title>
            </head>
            <body style="margin:0; padding:0; background-color:#f4f7f8; font-family:Arial, Helvetica, sans-serif; color:#1e293b;">
              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#f4f7f8; padding:18px 10px;">
                <tr>
                  <td align="center">
                    <table role="presentation" width="600" cellspacing="0" cellpadding="0" border="0" style="max-width:600px; width:100%%; background-color:#ffffff; border:1px solid #e2e8f0; border-radius:12px; overflow:hidden;">

                      <!-- Header -->
                      <tr>
                        <td style="padding:20px 24px 10px 24px;">
                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0">
                            <tr>
                              <td align="left" valign="bottom" style="padding-bottom:6px;">
                                <a href="%s" style="color:#1e293b; text-decoration:none; font-size:13px; font-weight:bold;">%s</a>
                              </td>
                              <td align="right" valign="middle">
                                <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="background:linear-gradient(135deg, #1a5f6e 0%%, #0e3e49 100%%); background-color:#1a5f6e; border-radius:10px;">
                                  <tr>
                                    <td style="padding:7px 8px 7px 10px;" valign="middle">
                                      <img src="%s" width="32" height="32" alt="Thyronex Health Care" style="display:block; border-radius:8px;" />
                                    </td>
                                    <td style="padding:7px 14px 7px 2px; text-align:left;" valign="middle">
                                      <div style="font-size:15px; font-weight:800; color:#ffffff; line-height:1.1;">Thyronex Health Care</div>
                                      <div style="font-size:9px; color:#ccfbf1; margin-top:2px;">Where Accuracy Meets Care</div>
                                    </td>
                                  </tr>
                                </table>
                              </td>
                            </tr>
                          </table>
                          <div style="height:2.5px; background-color:#1a5f6e; margin-top:10px; border-radius:2px;"></div>
                        </td>
                      </tr>

                      <!-- Body -->
                      <tr>
                        <td style="padding:14px 24px 20px 24px; font-size:14px; line-height:1.65;">
                          <p style="margin:0 0 14px 0; font-size:16px; font-weight:bold; color:#1a5f6e;">Hello %s,</p>
                          <p style="margin:0 0 14px 0;">
                            Your diagnostic test has been completed. We appreciate your trust in <strong>Thyronex Health Care</strong>.
                          </p>

                          <table role="presentation" width="100%%" cellspacing="0" cellpadding="8" border="0" style="background-color:#f0fdf9; border:1px solid #ccfbf1; border-radius:8px; font-size:13px; margin-bottom:16px;">
                            <tr>
                              <td width="35%%" style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Booking ID</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a; border-bottom:1px solid #ccfbf1;">Package</td>
                              <td style="color:#1e293b; border-bottom:1px solid #ccfbf1;">%s</td>
                            </tr>
                            <tr>
                              <td style="font-weight:bold; color:#0f172a;">Schedule</td>
                              <td style="color:#1e293b;">%s</td>
                            </tr>
                          </table>

                          <p style="margin:0 0 14px 0;">
                            Your verified report will be emailed to you and made available under <strong>My Bookings</strong> on <a href="%s" style="color:#1a5f6e; font-weight:bold; text-decoration:underline;">our website</a> shortly.
                          </p>

                          <p style="margin:0;">
                            Take Care,<br />
                            <strong style="color:#1a5f6e;">Team Thyronex Health Care</strong>
                          </p>
                        </td>
                      </tr>

                      <!-- Footer -->
                      <tr>
                        <td align="center" style="background-color:#1a5f6e; color:#ffffff; padding:10px 16px; font-size:13px; font-weight:bold;">
                          We are Thyronex Health Care - Your Diagnostic Partner (Powered by Thyrocare)
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="padding:12px 20px; background-color:#ffffff; font-size:12px; color:#334155;">
                          Visit us at <a href="%s" style="color:#1a5f6e; font-weight:bold; text-decoration:underline;">%s</a> or call <strong>%s</strong>
                        </td>
                      </tr>
                      <tr>
                        <td align="center" style="background-color:#0f172a; color:#cbd5e1; padding:10px 16px; font-size:11px;">
                          Copyright &copy; 2026 Thyronex Health Care. All Rights Reserved.
                        </td>
                      </tr>

                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """.formatted(
                websiteUrl, domain, logoUrl,
                patientName,
                bookingId, packageName, scheduleDate,
                websiteUrl,
                websiteUrl, domain, "+91 " + contactPhone
            );
    }
}