package com.healthapp.doctor_booking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

@Service
public class ResponseEncryptionService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int IV_LENGTH_BYTES = 12;

    private final ObjectMapper objectMapper;
    private final SecretKey secretKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public ResponseEncryptionService(
            ObjectMapper objectMapper,
            @Value("${api.encryption.key:}") String base64Key) {
        this.objectMapper = objectMapper;
        if (base64Key != null && !base64Key.isBlank()) {
            byte[] decoded = Base64.getDecoder().decode(base64Key.trim());
            if (decoded.length != 32) {
                throw new IllegalArgumentException("api.encryption.key must be a Base64-encoded 256-bit (32-byte) key");
            }
            this.secretKey = new SecretKeySpec(decoded, "AES");
        } else {
            this.secretKey = null;
        }
    }

    public boolean isEnabled() {
        return this.secretKey != null;
    }

    public Map<String, Object> encryptPayload(Object payload) throws Exception {
        byte[] plainBytes = objectMapper.writeValueAsBytes(payload);
        byte[] iv = new byte[IV_LENGTH_BYTES];
        secureRandom.nextBytes(iv);

        Cipher cipher = Cipher.getInstance(ALGORITHM);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
        byte[] cipherBytes = cipher.doFinal(plainBytes);

        return Map.of(
            "encrypted", true,
            "alg", "AES-256-GCM",
            "iv", Base64.getEncoder().encodeToString(iv),
            "data", Base64.getEncoder().encodeToString(cipherBytes)
        );
    }
}