package com.capdi.backend.domain.payment.controller;

import com.capdi.backend.domain.payment.dto.GuestPaymentAccessResponse;
import com.capdi.backend.domain.payment.dto.PaymentAttemptRequest;
import com.capdi.backend.domain.payment.dto.PaymentAttemptResponse;
import com.capdi.backend.domain.payment.dto.PaymentCheckoutResponse;
import com.capdi.backend.domain.payment.dto.PaymentConfirmationRequest;
import com.capdi.backend.domain.payment.dto.PaymentOrderRequest;
import com.capdi.backend.domain.payment.dto.PaymentResponse;
import com.capdi.backend.domain.payment.service.*;
import com.capdi.backend.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/announcements/guest/{code}/payment")
public class GuestPaymentCapabilityController {
    private final GuestPaymentCapabilityService capabilities;
    private final PaymentOrderService orders;
    private final PaymentExecutionService execution;
    private final PaymentCheckoutService checkout;
    private static final String READ = "PAYMENT_STATUS_READ";
    private static final String CREATE = "PAYMENT_ORDER_CREATE";
    private static final String ATTEMPT = "PAYMENT_ATTEMPT_EXECUTE";

    @PostMapping("/read-capability")
    public ApiResponse<GuestPaymentAccessResponse> readCapability(@PathVariable String code,
            @RequestHeader(value="X-Phone-Token",required=false) String phone) {
        return ApiResponse.ok(capabilities.issue(code, phone, READ));
    }
    @PostMapping("/order-capability")
    public ApiResponse<GuestPaymentAccessResponse> orderCapability(@PathVariable String code,
            @RequestHeader(value="X-Phone-Token",required=false) String phone) {
        return ApiResponse.ok(capabilities.issue(code, phone, CREATE));
    }
    @PostMapping("/attempt-capability")
    public ApiResponse<GuestPaymentAccessResponse> attemptCapability(@PathVariable String code,
            @RequestHeader(value="X-Phone-Token",required=false) String phone) {
        return ApiResponse.ok(capabilities.issue(code, phone, ATTEMPT));
    }

    @PostMapping("/orders")
    public ResponseEntity<ApiResponse<PaymentResponse>> createOrder(@PathVariable String code,
            @RequestHeader(value="X-Guest-Payment-Token",required=false) String token,
            @RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody PaymentOrderRequest request) {
        var result=orders.createFor(capabilities.actor(code,token,CREATE,null),code,key,request);
        return ResponseEntity.status(result.created()?HttpStatus.CREATED:HttpStatus.OK).body(ApiResponse.ok(result.response()));
    }
    @GetMapping("/orders/{paymentId}")
    public ApiResponse<PaymentResponse> readOrder(@PathVariable String code,@PathVariable Long paymentId,
            @RequestHeader(value="X-Guest-Payment-Token",required=false) String token) {
        return ApiResponse.ok(orders.getFor(capabilities.actor(code,token,READ,paymentId),paymentId));
    }
    @PostMapping("/orders/{paymentId}/attempts")
    public ApiResponse<PaymentAttemptResponse> prepare(@PathVariable String code,@PathVariable Long paymentId,
            @RequestHeader(value="X-Guest-Payment-Token",required=false) String token,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody PaymentAttemptRequest request) {
        return ApiResponse.ok(execution.prepareFor(capabilities.actor(code,token,ATTEMPT,paymentId),paymentId,key,request.getMethod()));
    }
    @GetMapping("/orders/{paymentId}/attempts/{attemptId}")
    public ApiResponse<PaymentAttemptResponse> readAttempt(@PathVariable String code,@PathVariable Long paymentId,@PathVariable Long attemptId,
            @RequestHeader(value="X-Guest-Payment-Token",required=false) String token) {
        return ApiResponse.ok(execution.readFor(capabilities.actor(code,token,ATTEMPT,paymentId),paymentId,attemptId));
    }
    @GetMapping("/orders/{paymentId}/attempts/{attemptId}/checkout")
    public ApiResponse<PaymentCheckoutResponse> checkout(@PathVariable String code,@PathVariable Long paymentId,@PathVariable Long attemptId,
            @RequestHeader(value="X-Guest-Payment-Token",required=false) String token) {
        return ApiResponse.ok(checkout.readFor(capabilities.actor(code,token,ATTEMPT,paymentId),paymentId,attemptId));
    }
    @PostMapping("/orders/{paymentId}/attempts/{attemptId}/confirmations")
    public ApiResponse<PaymentAttemptResponse> confirm(@PathVariable String code,@PathVariable Long paymentId,@PathVariable Long attemptId,
            @RequestHeader(value="X-Guest-Payment-Token",required=false) String token,@Valid @RequestBody PaymentConfirmationRequest request) {
        return ApiResponse.ok(execution.confirmFor(capabilities.actor(code,token,ATTEMPT,paymentId),paymentId,attemptId,request.getConfirmationReference()));
    }
    @PostMapping("/orders/{paymentId}/attempts/{attemptId}/reconciliations")
    public ApiResponse<PaymentAttemptResponse> reconcile(@PathVariable String code,@PathVariable Long paymentId,@PathVariable Long attemptId,
            @RequestHeader(value="X-Guest-Payment-Token",required=false) String token) {
        return ApiResponse.ok(execution.reconcileFor(capabilities.actor(code,token,ATTEMPT,paymentId),paymentId,attemptId));
    }
}
