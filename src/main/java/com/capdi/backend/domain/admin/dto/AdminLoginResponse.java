package com.capdi.backend.domain.admin.dto;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class AdminLoginResponse {

    private String status;
    private String name;
    private String challengeToken;
    private String otpAuthUri;
    private Long expiresIn;
    private String accessToken;

    public static AdminLoginResponse challenge(String status, String name, String challengeToken,
                                               String otpAuthUri, long expiresIn) {
        return AdminLoginResponse.builder()
                .status(status)
                .name(name)
                .challengeToken(challengeToken)
                .otpAuthUri(otpAuthUri)
                .expiresIn(expiresIn)
                .build();
    }

    public static AdminLoginResponse authenticated(String name, String accessToken, long expiresIn) {
        return AdminLoginResponse.builder()
                .status("AUTHENTICATED")
                .name(name)
                .accessToken(accessToken)
                .expiresIn(expiresIn)
                .build();
    }
}
