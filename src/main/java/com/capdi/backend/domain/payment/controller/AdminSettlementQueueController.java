package com.capdi.backend.domain.payment.controller;
import com.capdi.backend.domain.payment.service.AdminSettlementQueueService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
@RestController @RequiredArgsConstructor @PreAuthorize("hasRole('ADMIN')")
@RequestMapping("/admin/settlement-queue")
public class AdminSettlementQueueController {
 private final AdminSettlementQueueService service;
 private final com.capdi.backend.domain.payment.service.SandboxSettlementService sandbox;
 @PostMapping("/{paymentId}/simulations")
 public ApiResponse<com.capdi.backend.domain.payment.dto.FinancialWorkflowResponse> simulate(@AuthenticationPrincipal CustomUserDetails user,@PathVariable Long paymentId,
   @jakarta.validation.Valid @RequestBody com.capdi.backend.domain.payment.service.SandboxSettlementService.Request body){return ApiResponse.ok(sandbox.simulate(user.getUserId(),paymentId,body));}

 @GetMapping
 public ApiResponse<AdminSettlementQueueService.Page> list(@AuthenticationPrincipal CustomUserDetails user,
   @RequestParam(defaultValue="PENDING") String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return ApiResponse.ok(service.list(user.getUserId(),status,page,size));}
 @GetMapping("/{paymentId}")
 public ApiResponse<AdminSettlementQueueService.Detail> detail(@AuthenticationPrincipal CustomUserDetails user,@PathVariable Long paymentId){return ApiResponse.ok(service.detail(user.getUserId(),paymentId));}
}
