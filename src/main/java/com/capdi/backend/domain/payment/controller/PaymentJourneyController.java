package com.capdi.backend.domain.payment.controller;

import com.capdi.backend.domain.payment.service.PaymentJourneyService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
@PreAuthorize("hasAnyRole('CLIENT','EXPERT','ADMIN')")
public class PaymentJourneyController {
    private final PaymentJourneyService service;
    @GetMapping("/announcements/{code}/payment-context")
    public ApiResponse<PaymentJourneyService.Context> read(
            @AuthenticationPrincipal CustomUserDetails user, @PathVariable String code) {
        return ApiResponse.ok(service.read(user.getUserId(), code));
    }
}
