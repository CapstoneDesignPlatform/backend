package com.capdi.backend.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PhoneSendRequest(
        @NotBlank(message = "휴대폰 번호가 없습니다.") String phone,
        @NotNull(message = "용도가 없습니다.") PhoneVerificationPurpose purpose
) {}
