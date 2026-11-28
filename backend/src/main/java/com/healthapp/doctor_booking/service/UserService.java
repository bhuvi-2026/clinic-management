package com.healthapp.doctor_booking.service;

import com.healthapp.doctor_booking.model.User;
import com.healthapp.doctor_booking.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;

@Service
public class UserService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WhatsAppService whatsAppService;

    private final SecureRandom secureRandom = new SecureRandom();

    public String generateAndSaveOtp(String mobileNumber) {
        String sanitized = mobileNumber.replaceAll("[^0-9]", "");
        if (sanitized.startsWith("91") && sanitized.length() == 12) {
            sanitized = sanitized.substring(2);
        }
        final String cleanMobile = sanitized;

        User user = userRepository.findByMobileNumber(cleanMobile)
                .orElseGet(() -> {
                    User newUser = new User();
                    newUser.setMobileNumber(cleanMobile);
                    return newUser;
                });

        LocalDateTime now = LocalDateTime.now();

        // 2-minute (120 seconds) cooldown before allowing a Resend OTP request
        if (user.getLastOtpRequestedAt() != null &&
            user.getLastOtpRequestedAt().plusSeconds(120).isAfter(now)) {
            long secondsLeft = 120 - java.time.Duration.between(user.getLastOtpRequestedAt(), now).getSeconds();
            throw new IllegalStateException("Please wait " + Math.max(secondsLeft, 1) + " seconds before requesting a new OTP.");
        }

        // Generate 6-digit OTP
        String otp = String.format("%06d", secureRandom.nextInt(1000000));

        user.setCurrentOtp(otp);
        user.setOtpExpiry(now.plusMinutes(2)); // Expires after 2 minutes
        user.setLastOtpRequestedAt(now);
        user.setOtpAttemptCount(0);

        userRepository.save(user);

        // Dispatch OTP via WhatsApp
        whatsAppService.sendOtpWhatsApp(cleanMobile, otp);

        return otp;
    }

    public boolean verifyOtp(String mobileNumber, String typedOtp) {
        String sanitized = mobileNumber.replaceAll("[^0-9]", "");
        if (sanitized.startsWith("91") && sanitized.length() == 12) {
            sanitized = sanitized.substring(2);
        }
        final String cleanMobile = sanitized;
        final String cleanOtp = typedOtp != null ? typedOtp.trim() : "";

        User user = userRepository.findByMobileNumber(cleanMobile)
                .orElseThrow(() -> new IllegalArgumentException("User not found for mobile: " + cleanMobile));

        LocalDateTime now = LocalDateTime.now();

        if (user.getOtpAttemptCount() != null && user.getOtpAttemptCount() >= 5) {
            user.setCurrentOtp(null);
            userRepository.save(user);
            throw new IllegalStateException("Too many incorrect attempts. Please click Resend OTP.");
        }

        // Check if 2-minute window has passed
        if (user.getOtpExpiry() == null || user.getOtpExpiry().isBefore(now)) {
            user.setCurrentOtp(null);
            userRepository.save(user);
            throw new IllegalStateException("OTP has expired after 2 minutes. Please click Resend OTP.");
        }

        if (cleanOtp.equals(user.getCurrentOtp())) {
            user.setCurrentOtp(null);
            user.setOtpExpiry(null);
            user.setOtpAttemptCount(0);
            userRepository.save(user);
            return true;
        } else {
            user.setOtpAttemptCount((user.getOtpAttemptCount() != null ? user.getOtpAttemptCount() : 0) + 1);
            userRepository.save(user);
            return false;
        }
    }
}