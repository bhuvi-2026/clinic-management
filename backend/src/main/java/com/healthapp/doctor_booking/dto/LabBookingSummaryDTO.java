package com.healthapp.doctor_booking.dto;

import com.healthapp.doctor_booking.model.LabBooking;
import java.time.LocalDateTime;

public record LabBookingSummaryDTO(
    Long id,
    String patientName,
    String packageName,
    String schedule,
    String email,
    String address,
    int patientCount,
    boolean hardcopy,
    String patientPhone,
    String status,
    LocalDateTime bookedAt,
    boolean hasReport
) {
    public static LabBookingSummaryDTO fromEntity(LabBooking b) {
        boolean reportExists = b.getReportData() != null && !b.getReportData().isBlank();
        return new LabBookingSummaryDTO(
            b.getId(),
            b.getPatientName(),
            b.getPackageName(),
            b.getSchedule(),
            b.getEmail(),
            b.getAddress(),
            b.getPatientCount(),
            b.isHardcopy(),
            b.getPatientPhone(),
            b.getStatus(),
            b.getBookedAt(),
            reportExists
        );
    }
}