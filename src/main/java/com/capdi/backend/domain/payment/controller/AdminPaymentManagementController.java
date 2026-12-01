package com.capdi.backend.domain.payment.controller;

import com.capdi.backend.domain.payment.dto.AdminPaymentManagementDtos.*;
import com.capdi.backend.domain.payment.entity.PaymentMethod;
import com.capdi.backend.domain.payment.entity.PaymentStatus;
import com.capdi.backend.domain.payment.entity.PaymentRefundRequest;
import com.capdi.backend.domain.payment.service.AdminPaymentManagementService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminPaymentManagementController {
    private final AdminPaymentManagementService service;

    @GetMapping("/payments")
    public ResponseEntity<ApiResponse<Page<PaymentItem>>> payments(@AuthenticationPrincipal CustomUserDetails user,
            @RequestParam(required = false) Long paymentId,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) PaymentMethod method,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidTo,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(service.payments(user.getUserId(), paymentId, status, method, paidFrom, paidTo, page, size)));
    }

    @GetMapping("/payments/{paymentId}")
    public ResponseEntity<ApiResponse<PaymentDetail>> payment(@AuthenticationPrincipal CustomUserDetails user, @PathVariable Long paymentId) {
        return ResponseEntity.ok(ApiResponse.ok(service.payment(user.getUserId(), paymentId)));
    }

    @GetMapping("/refunds")
    public ResponseEntity<ApiResponse<Page<RefundItem>>> refunds(@AuthenticationPrincipal CustomUserDetails user,
            @RequestParam(required = false) Long refundId, @RequestParam(required = false) Long paymentId,
            @RequestParam(required = false) PaymentRefundRequest.State state,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate requestedFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate requestedTo,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(service.refunds(user.getUserId(), refundId, paymentId, state, requestedFrom, requestedTo, page, size)));
    }

    @GetMapping("/refunds/{refundId}")
    public ResponseEntity<ApiResponse<RefundDetail>> refund(@AuthenticationPrincipal CustomUserDetails user, @PathVariable Long refundId) {
        return ResponseEntity.ok(ApiResponse.ok(service.refund(user.getUserId(), refundId)));
    }
}
