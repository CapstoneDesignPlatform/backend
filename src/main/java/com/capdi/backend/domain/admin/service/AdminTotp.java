package com.capdi.backend.domain.admin.service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

final class AdminTotp {

    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final int SECRET_BYTES = 20;
    private static final int CODE_DIGITS = 6;
    private static final int PERIOD_SECONDS = 30;
    private static final int ALLOWED_DRIFT_STEPS = 1;
    private static final SecureRandom RANDOM = new SecureRandom();

    private AdminTotp() {
    }

    static String newSecret() {
        byte[] bytes = new byte[SECRET_BYTES];
        RANDOM.nextBytes(bytes);
        return base32Encode(bytes);
    }

    static String provisioningUri(String secret, String accountName) {
        String issuer = "CAPDI";
        String label = encode(issuer) + "%3A" + encode(accountName);
        return "otpauth://totp/" + label
                + "?secret=" + secret
                + "&issuer=" + encode(issuer)
                + "&algorithm=SHA1&digits=" + CODE_DIGITS
                + "&period=" + PERIOD_SECONDS;
    }

    /** Returns the matching time step, or null when the code does not match. */
    static Long matchingTimeStep(String secret, String code, long epochSeconds) {
        if (code == null || !code.matches("\\d{" + CODE_DIGITS + "}")) {
            return null;
        }
        long currentStep = epochSeconds / PERIOD_SECONDS;
        byte[] supplied = code.getBytes(StandardCharsets.US_ASCII);
        byte[] key = base32Decode(secret);
        for (long step = currentStep - ALLOWED_DRIFT_STEPS;
             step <= currentStep + ALLOWED_DRIFT_STEPS; step++) {
            if (step >= 0 && MessageDigest.isEqual(supplied, codeForStep(key, step).getBytes(StandardCharsets.US_ASCII))) {
                return step;
            }
        }
        return null;
    }

    static String codeForTimeStep(String secret, long timeStep) {
        return codeForStep(base32Decode(secret), timeStep);
    }

    private static String codeForStep(byte[] key, long step) {
        try {
            byte[] counter = ByteBuffer.allocate(Long.BYTES).putLong(step).array();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] digest = mac.doFinal(counter);
            int offset = digest[digest.length - 1] & 0x0f;
            int binary = ((digest[offset] & 0x7f) << 24)
                    | ((digest[offset + 1] & 0xff) << 16)
                    | ((digest[offset + 2] & 0xff) << 8)
                    | (digest[offset + 3] & 0xff);
            int otp = binary % 1_000_000;
            return String.format(Locale.ROOT, "%0" + CODE_DIGITS + "d", otp);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("TOTP calculation is unavailable", e);
        }
    }

    private static String base32Encode(byte[] bytes) {
        StringBuilder encoded = new StringBuilder((bytes.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsInBuffer = 0;
        for (byte value : bytes) {
            buffer = (buffer << 8) | (value & 0xff);
            bitsInBuffer += 8;
            while (bitsInBuffer >= 5) {
                encoded.append(BASE32.charAt((buffer >> (bitsInBuffer - 5)) & 0x1f));
                bitsInBuffer -= 5;
            }
        }
        if (bitsInBuffer > 0) {
            encoded.append(BASE32.charAt((buffer << (5 - bitsInBuffer)) & 0x1f));
        }
        return encoded.toString();
    }

    private static byte[] base32Decode(String value) {
        String normalized = value.toUpperCase(java.util.Locale.ROOT).replace("=", "");
        byte[] decoded = new byte[normalized.length() * 5 / 8];
        int buffer = 0;
        int bitsInBuffer = 0;
        int index = 0;
        for (char character : normalized.toCharArray()) {
            int digit = BASE32.indexOf(character);
            if (digit < 0) {
                throw new IllegalArgumentException("Invalid Base32 TOTP secret");
            }
            buffer = (buffer << 5) | digit;
            bitsInBuffer += 5;
            if (bitsInBuffer >= 8) {
                decoded[index++] = (byte) ((buffer >> (bitsInBuffer - 8)) & 0xff);
                bitsInBuffer -= 8;
            }
        }
        return decoded;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
