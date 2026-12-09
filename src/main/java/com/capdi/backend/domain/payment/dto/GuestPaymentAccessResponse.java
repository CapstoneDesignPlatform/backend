package com.capdi.backend.domain.payment.dto;

public record GuestPaymentAccessResponse(String accessToken, String tokenType, long expiresIn, String scope) {
    public static GuestPaymentAccessResponse of(String token, long expires, String scope) {
        return new GuestPaymentAccessResponse(token, "Bearer", expires, scope);
    }
}
