package com.capdi.backend.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PhoneVerifyRequest(
        @NotBlank(message = "휴대폰 번호가 없습니다.") String phone,
        @Pattern(regexp = "\\d{6}", message = "인증번호는 6자리 숫자입니다.") String code
) {}
