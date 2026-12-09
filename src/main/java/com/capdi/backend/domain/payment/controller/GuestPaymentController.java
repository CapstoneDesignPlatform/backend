package com.capdi.backend.domain.payment.controller;
import com.capdi.backend.domain.payment.dto.*;
import com.capdi.backend.domain.payment.service.*;
import com.capdi.backend.global.jwt.JwtUtil;
import com.capdi.backend.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestController @RequiredArgsConstructor @RequestMapping("/guest")
public class GuestPaymentController {
 private final JwtUtil jwt;private final GuestPaymentAccess access;private final PaymentOrderService orders;
 private final PaymentExecutionService execution;private final PaymentCheckoutService checkout;private final PaymentJourneyService journey;
 private PaymentActor actor(String token,Long payment){return access.payment(jwt.getVerifiedPhone(token),payment);}
 @GetMapping("/announcements/{code}/payment-context")
 public ApiResponse<PaymentJourneyService.Context> context(@RequestHeader(value="X-Phone-Token",required=false) String token,@PathVariable String code){return ApiResponse.ok(journey.readGuest(access.announcement(jwt.getVerifiedPhone(token),code),code));}
 @PostMapping("/announcements/{code}/payments")
 public ResponseEntity<ApiResponse<PaymentResponse>> create(@RequestHeader(value="X-Phone-Token",required=false) String token,@PathVariable String code,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody PaymentOrderRequest body){var result=orders.createFor(access.announcement(jwt.getVerifiedPhone(token),code),code,key,body);return ResponseEntity.status(result.created()?201:200).body(ApiResponse.ok(result.response()));}
 @GetMapping("/payments/{payment}")
 public ApiResponse<PaymentResponse> read(@RequestHeader(value="X-Phone-Token",required=false) String token,@PathVariable Long payment){return ApiResponse.ok(orders.getFor(actor(token,payment),payment));}
 @PostMapping("/payments/{payment}/attempts")
 public ApiResponse<PaymentAttemptResponse> prepare(@RequestHeader(value="X-Phone-Token",required=false) String token,@PathVariable Long payment,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody PaymentAttemptRequest body){return ApiResponse.ok(execution.prepareFor(actor(token,payment),payment,key,body.getMethod()));}
 @GetMapping("/payments/{payment}/attempts/{attempt}")
 public ApiResponse<PaymentAttemptResponse> attempt(@RequestHeader(value="X-Phone-Token",required=false) String token,@PathVariable Long payment,@PathVariable Long attempt){return ApiResponse.ok(execution.readFor(actor(token,payment),payment,attempt));}
 @GetMapping("/payments/{payment}/attempts/{attempt}/checkout")
 public ApiResponse<PaymentCheckoutResponse> checkout(@RequestHeader(value="X-Phone-Token",required=false) String token,@PathVariable Long payment,@PathVariable Long attempt){return ApiResponse.ok(checkout.readFor(actor(token,payment),payment,attempt));}
 @PostMapping("/payments/{payment}/attempts/{attempt}/confirmations")
 public ApiResponse<PaymentAttemptResponse> confirm(@RequestHeader(value="X-Phone-Token",required=false) String token,@PathVariable Long payment,@PathVariable Long attempt,@Valid @RequestBody PaymentConfirmationRequest body){return ApiResponse.ok(execution.confirmFor(actor(token,payment),payment,attempt,body.getConfirmationReference()));}
 @PostMapping("/payments/{payment}/attempts/{attempt}/reconciliations")
 public ApiResponse<PaymentAttemptResponse> reconcile(@RequestHeader(value="X-Phone-Token",required=false) String token,@PathVariable Long payment,@PathVariable Long attempt){return ApiResponse.ok(execution.reconcileFor(actor(token,payment),payment,attempt));}
}
