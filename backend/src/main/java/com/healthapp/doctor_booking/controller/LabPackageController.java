package com.healthapp.doctor_booking.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.healthapp.doctor_booking.dto.LabBookingSummaryDTO;
import com.healthapp.doctor_booking.dto.LabPackageDTO;
import com.healthapp.doctor_booking.model.LabBooking;
import com.healthapp.doctor_booking.model.LabBookingRequest;
import com.healthapp.doctor_booking.service.EmailService;
import com.healthapp.doctor_booking.service.LabService;
import com.healthapp.doctor_booking.service.ResponseEncryptionService;
import com.healthapp.doctor_booking.service.WhatsAppService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/api/lab-packages")
@CrossOrigin(origins = "*", allowedHeaders = "*")
public class LabPackageController {

    @Autowired
    private LabService labService;

    @Autowired
    private EmailService emailService;

    @Autowired
    private WhatsAppService whatsAppService;

    @Autowired
    private ResponseEncryptionService encryptionService;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${admin.secret.key}")
    private String adminSecretKey;

    @Value("${lab.owner.email}")
    private String defaultOwnerEmail;

    @Value("${business.email}")
    private String businessEmail;

    @Value("${lab.contact.phone:}")
    private String contactPhone;

    @Value("${lab.contact.name:}")
    private String contactName;

    @Value("${lab.contact.timings:}")
    private String contactTimings;

    @GetMapping
    public ResponseEntity getLabPackages(
            @RequestParam(value = "category", required = false, defaultValue = "ALL") String category) {
        List packages = labService.getPackagesByCategory(category);
        return ResponseEntity.ok(packages);
    }

    @PostMapping(value = { "/confirm-booking", "/bookings" })
    public ResponseEntity confirmBooking(
            @RequestBody LabBookingRequest request,
            @RequestHeader(value = "Clinic-Owner-Email", required = false) String ownerEmailHeader) {
        try {
            if (request.getPackageName() == null || request.getPackageName().trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Package name is required"));
            }
            if (request.getPatientPhone() == null || request.getPatientPhone().trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Patient phone number is required"));
            }

            LabBooking savedBooking = labService.bookTest(request);
            final String resolvedOwnerEmail = (ownerEmailHeader != null && !ownerEmailHeader.trim().isEmpty())
                    ? ownerEmailHeader : defaultOwnerEmail;

            CompletableFuture.runAsync(() -> {
                try {
                    emailService.sendLabBookingNotificationToOwner(resolvedOwnerEmail, savedBooking);
                    emailService.sendLabBookingConfirmationToUser(savedBooking);
                } catch (Exception ex) {
                    System.err.println("[EMAIL NOTIFICATION ERROR] " + ex.getMessage());
                }
                try {
                    whatsAppService.sendBookingWhatsApp(resolvedOwnerEmail, savedBooking);
                } catch (Exception ex) {
                    System.err.println("[WHATSAPP NOTIFICATION ERROR] " + ex.getMessage());
                }
            });

            return ResponseEntity.ok(savedBooking);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to save booking: " + e.getMessage()));
        }
    }

    @GetMapping(value = { "/history", "/bookings/history" })
    public ResponseEntity<?> getBookingHistory(
            @RequestParam(value = "mobile", required = false) String mobile,
            @RequestHeader(value = "X-Verified-Mobile", required = false) String verifiedMobile) {
        String cleanVerified = normalizePhone(verifiedMobile);
        String cleanTarget = !cleanVerified.isEmpty() ? cleanVerified : normalizePhone(mobile);

        if (cleanTarget.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Verified mobile number is required"));
        }
        if (cleanVerified.isEmpty() || !cleanVerified.equals(cleanTarget)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "OTP verification required for this mobile number"));
        }

        List<LabBookingSummaryDTO> history = labService.getBookingsByMobile(cleanTarget)
                .stream()
                .map(LabBookingSummaryDTO::fromEntity)
                .toList();

        try {
            return ResponseEntity.ok(
                    encryptionService.isEnabled() ? encryptionService.encryptPayload(history) : history);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to encrypt history response"));
        }
    }

    @GetMapping("/admin/all-bookings")
    public ResponseEntity<?> getAllBookingsForAdmin(
            @RequestHeader(value = "X-Admin-Key", required = false) String key) {
        if (key == null || !key.equals(adminSecretKey)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized access"));
        }

        List<LabBookingSummaryDTO> bookings = labService.getAllBookings()
                .stream()
                .map(LabBookingSummaryDTO::fromEntity)
                .toList();

        try {
            return ResponseEntity.ok(
                    encryptionService.isEnabled() ? encryptionService.encryptPayload(bookings) : bookings
            );
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to encrypt bookings response"));
        }
    }

    private String normalizePhone(String raw) {
        if (raw == null) return "";
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.startsWith("91") && digits.length() == 12) {
            return digits.substring(2);
        }
        return digits;
    }

    @PostMapping("/bookings/{id}/submit-report")
    public ResponseEntity submitReport(
            @PathVariable("id") Long bookingId,
            @RequestBody Map payload,
            @RequestHeader(value = "X-Admin-Key", required = false) String key) {

        if (key == null || !key.equals(adminSecretKey)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized Admin Key"));
        }

        try {
            String reportJson = payload.get("reportJson") != null ? payload.get("reportJson").toString() : null;
            String pdfBase64 = payload.get("pdfBase64") != null ? payload.get("pdfBase64").toString() : null;
            String fileName = payload.get("fileName") != null ? payload.get("fileName").toString() : null;

            List pdfsToSend = new ArrayList();

            if (reportJson != null && !reportJson.trim().isEmpty()) {
                try {
                    ObjectMapper mapper = new ObjectMapper();
                    JsonNode root = mapper.readTree(reportJson);
                    if (root.has("reports") && root.get("reports").isArray()) {
                        for (int i = 0; i < root.get("reports").size(); i++) {
                            JsonNode itemNode = root.get("reports").get(i);
                            String itemPdf = (itemNode.has("pdfBase64") && !itemNode.get("pdfBase64").isNull())
                                    ? itemNode.get("pdfBase64").asText()
                                    : null;
                            if (itemPdf != null && !itemPdf.trim().isEmpty()) {
                                String itemFileName = (itemNode.has("fileName") && !itemNode.get("fileName").isNull()
                                        && !itemNode.get("fileName").asText().trim().isEmpty())
                                        ? itemNode.get("fileName").asText()
                                        : ("Thyronex_Report_Booking_" + bookingId + "_" + (i + 1) + ".pdf");

                                Map pdfEntry = new HashMap();
                                pdfEntry.put("pdfBase64", itemPdf);
                                pdfEntry.put("fileName", itemFileName);
                                pdfsToSend.add(pdfEntry);
                            }
                        }
                    }
                } catch (Exception ex) {
                    System.err.println("[WARN] Failed to parse reports array: " + ex.getMessage());
                }
            }

            if (pdfsToSend.isEmpty() && pdfBase64 != null && !pdfBase64.trim().isEmpty()) {
                String fallbackFileName = (fileName != null && !fileName.trim().isEmpty())
                        ? fileName
                        : ("Thyronex_Report_Booking_" + bookingId + ".pdf");

                Map pdfEntry = new HashMap();
                pdfEntry.put("pdfBase64", pdfBase64);
                pdfEntry.put("fileName", fallbackFileName);
                pdfsToSend.add(pdfEntry);
            }

            final String finalPdf = !pdfsToSend.isEmpty()
                    ? ((Map) pdfsToSend.get(0)).get("pdfBase64").toString()
                    : pdfBase64;
            final String finalFileName = !pdfsToSend.isEmpty()
                    ? ((Map) pdfsToSend.get(0)).get("fileName").toString()
                    : ((fileName != null && !fileName.trim().isEmpty())
                            ? fileName : ("Thyronex_Report_Booking_" + bookingId + ".pdf"));
            final List finalPdfsToSend = pdfsToSend;

            LabBooking updatedBooking = labService.completeBooking(bookingId, reportJson);

            CompletableFuture.runAsync(() -> {
                try {
                    emailService.sendTestCompletionWithPdf(updatedBooking, finalPdf);
                } catch (Exception ex) {
                    System.err.println("[EMAIL COMPLETION ERROR] " + ex.getMessage());
                }
                try {
                    if (!finalPdfsToSend.isEmpty()) {
                        whatsAppService.sendCompletionWhatsAppWithPdfs(updatedBooking, finalPdfsToSend);
                    } else {
                        whatsAppService.sendCompletionWhatsAppWithPdf(updatedBooking, finalPdf, finalFileName);
                    }
                } catch (Exception ex) {
                    System.err.println("[WHATSAPP COMPLETION ERROR] " + ex.getMessage());
                }
            });

            return ResponseEntity.ok(updatedBooking);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to submit report: " + e.getMessage()));
        }
    }

    @GetMapping("/contact-info")
    public ResponseEntity getContactInfo() {
        Map info = new HashMap();
        info.put("phone", contactPhone);
        info.put("email", defaultOwnerEmail);
        info.put("businessEmail", businessEmail);
        info.put("inCharge", contactName);
        info.put("timings", contactTimings);
        return ResponseEntity.ok(info);
    }
}