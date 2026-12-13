package com.healthapp.doctor_booking.service;

import com.healthapp.doctor_booking.model.LabBooking;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class WhatsAppService {

    private final WebClient webClient;

    @Value("${lab.owner.whatsapp}")
    private String defaultOwnerPhone;

    @Value("${lab.contact.phone}")
    private String contactPhone;

    @Value("${business.email}")
    private String businessEmail;

    @Value("${website.url}")
    private String websiteUrl;

    public WhatsAppService(@Value("${whatsapp.api.url:http://localhost:3000}") String whatsappApiUrl) {
        ExchangeStrategies strategies = ExchangeStrategies.builder()
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(50 * 1024 * 1024))
                .build();

        this.webClient = WebClient.builder()
                .baseUrl(whatsappApiUrl)
                .exchangeStrategies(strategies)
                .build();
    }

    public void sendOtpWhatsApp(String patientPhone, String otp) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("patientPhone", patientPhone);
            payload.put("otp", otp);

            this.webClient.post()
                    .uri("/api/whatsapp/send-otp")
                    .bodyValue(payload)
                    .retrieve()
                    .toBodilessEntity()
                    .subscribe(
                        res -> System.out.println("[WHATSAPP OTP] Sent successfully to " + patientPhone),
                        err -> System.err.println("[WHATSAPP OTP ERROR] " + err.getMessage())
                    );
        } catch (Exception e) {
            System.err.println("Failed to invoke WhatsApp service for OTP: " + e.getMessage());
        }
    }

    public void sendBookingWhatsApp(String ownerEmail, LabBooking booking) {
        try {
            List<String> patientList = new ArrayList<>();
            if (booking.getPatientName() != null && !booking.getPatientName().isBlank()) {
                for (String name : booking.getPatientName().split("[,\\n]+")) {
                    String trimmed = name.trim();
                    if (!trimmed.isEmpty() && patientList.size() < 6) {
                        patientList.add(trimmed);
                    }
                }
            }

            Map<String, Object> payload = new HashMap<>();
            payload.put("bookingId", booking.getId());
            payload.put("patientName", booking.getPatientName() != null ? booking.getPatientName() : "");
            payload.put("patientList", patientList);
            payload.put("patientPhone", booking.getPatientPhone());
            payload.put("patientEmail", booking.getEmail() != null ? booking.getEmail() : "");
            payload.put("ownerEmail", ownerEmail != null ? ownerEmail : "");
            payload.put("packageName", booking.getPackageName());
            payload.put("schedule", booking.getSchedule());
            payload.put("address", booking.getAddress());
            payload.put("patientCount", booking.getPatientCount());
            payload.put("ownerPhone", defaultOwnerPhone);
            payload.put("contactPhone", contactPhone);
            payload.put("businessEmail", businessEmail);
            payload.put("websiteUrl", websiteUrl);

            this.webClient.post()
                    .uri("/api/whatsapp/send-booking")
                    .bodyValue(payload)
                    .retrieve()
                    .toBodilessEntity()
                    .subscribe(
                        res -> System.out.println("WhatsApp Booking Notification Sent successfully to patient & owner."),
                        err -> System.err.println("WhatsApp Notification Error: " + err.getMessage())
                    );
        } catch (Exception e) {
            System.err.println("Failed to invoke WhatsApp service for booking: " + e.getMessage());
        }
    }

    public void sendCompletionWhatsAppWithPdfs(LabBooking booking, List<?> pdfs) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("bookingId", booking.getId());
            payload.put("patientName", booking.getPatientName() != null ? booking.getPatientName() : "");
            payload.put("patientPhone", booking.getPatientPhone());
            payload.put("packageName", booking.getPackageName());
            payload.put("schedule", booking.getSchedule());
            payload.put("pdfs", pdfs != null ? pdfs : List.of());
            payload.put("contactPhone", contactPhone);
            payload.put("businessEmail", businessEmail);
            payload.put("websiteUrl", websiteUrl);

            this.webClient.post()
                    .uri("/api/whatsapp/send-completion")
                    .bodyValue(payload)
                    .retrieve()
                    .toBodilessEntity()
                    .subscribe(
                        res -> System.out.println("[WHATSAPP SUCCESS] Completion + PDFs dispatched to WhatsApp microservice."),
                        err -> System.err.println("[WHATSAPP ERROR] Failed to send PDFs to microservice: " + err.getMessage())
                    );
        } catch (Exception e) {
            System.err.println("Failed to invoke WhatsApp completion with PDFs: " + e.getMessage());
        }
    }

    public void sendCompletionWhatsAppWithPdf(LabBooking booking, String pdfBase64, String fileName) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("bookingId", booking.getId());
            payload.put("patientName", booking.getPatientName() != null ? booking.getPatientName() : "");
            payload.put("patientPhone", booking.getPatientPhone());
            payload.put("packageName", booking.getPackageName());
            payload.put("schedule", booking.getSchedule());
            payload.put("pdfBase64", pdfBase64 != null ? pdfBase64 : "");
            payload.put("fileName", fileName != null ? fileName : ("Report_" + booking.getId() + ".pdf"));
            payload.put("contactPhone", contactPhone);
            payload.put("businessEmail", businessEmail);
            payload.put("websiteUrl", websiteUrl);

            this.webClient.post()
                    .uri("/api/whatsapp/send-completion")
                    .bodyValue(payload)
                    .retrieve()
                    .toBodilessEntity()
                    .subscribe(
                        res -> System.out.println("[WHATSAPP SUCCESS] Completion + PDF dispatched to WhatsApp microservice."),
                        err -> System.err.println("[WHATSAPP ERROR] Failed to send to microservice: " + err.getMessage())
                    );
        } catch (Exception e) {
            System.err.println("Failed to invoke WhatsApp completion: " + e.getMessage());
        }
    }
}