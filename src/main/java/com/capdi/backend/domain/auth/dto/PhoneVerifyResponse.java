package com.capdi.backend.domain.auth.dto;

public record PhoneVerifyResponse(String phoneToken, long expiresIn) {}
