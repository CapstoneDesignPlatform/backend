package com.capdi.backend.domain.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class AdminOtpVerifyRequest {

    @NotBlank
    private String challengeToken;

    @NotBlank
    @Pattern(regexp = "\\d{6}")
    private String code;
}
