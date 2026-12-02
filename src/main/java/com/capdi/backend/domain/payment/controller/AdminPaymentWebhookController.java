package com.capdi.backend.domain.payment.controller;

import com.capdi.backend.domain.payment.dto.AdminPaymentWebhookDtos;
import com.capdi.backend.domain.payment.entity.PaymentWebhookEvent;
import com.capdi.backend.domain.payment.service.AdminPaymentWebhookService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/payment-webhook-events")
@PreAuthorize("hasRole('ADMIN')")
public class AdminPaymentWebhookController {
    private final AdminPaymentWebhookService service;

    @GetMapping
    public ResponseEntity<ApiResponse<Page<AdminPaymentWebhookDtos.EventItem>>> list(
            @RequestParam(required = false) PaymentWebhookEvent.State state,
            @RequestParam(required = false) Boolean deadLetter,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(service.list(state, deadLetter, page, size)));
    }

    @GetMapping("/{eventId}")
    public ResponseEntity<ApiResponse<AdminPaymentWebhookDtos.EventItem>> detail(@PathVariable Long eventId) {
        return ResponseEntity.ok(ApiResponse.ok(service.detail(eventId)));
    }

    @GetMapping("/{eventId}/reprocess-attempts")
    public ResponseEntity<ApiResponse<Page<AdminPaymentWebhookDtos.ActionItem>>> history(
            @PathVariable Long eventId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(service.history(eventId, page, size)));
    }

    @PostMapping("/{eventId}/reprocess")
    public ResponseEntity<ApiResponse<AdminPaymentWebhookDtos.ActionItem>> reprocess(
            @AuthenticationPrincipal CustomUserDetails user, @PathVariable Long eventId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AdminPaymentWebhookDtos.ReprocessRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(service.reprocess(user.getUserId(), eventId, idempotencyKey, request)));
    }
}
