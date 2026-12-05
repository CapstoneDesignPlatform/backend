package com.capdi.backend.domain.payment.controller;
import com.capdi.backend.domain.payment.service.InternalTaxService;
import com.capdi.backend.domain.payment.dto.InternalTaxRequests;
import com.capdi.backend.domain.payment.dto.AdminTaxDocumentListItem;
import com.capdi.backend.domain.payment.entity.InternalTaxDocument;
import com.capdi.backend.domain.payment.entity.PaymentTaxInvoiceDraft;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
@RestController @RequiredArgsConstructor @PreAuthorize("hasRole('ADMIN')") @RequestMapping("/admin")
public class InternalTaxController {
 private final InternalTaxService service;
 @GetMapping("/tax-documents")
 public ResponseEntity<ApiResponse<Page<AdminTaxDocumentListItem>>> search(@AuthenticationPrincipal CustomUserDetails u,
   @RequestParam(required=false) PaymentTaxInvoiceDraft.Kind kind,
   @RequestParam(required=false) InternalTaxDocument.State state,
   @RequestParam(required=false) Long paymentId,
   @RequestParam(required=false) String businessQuery,
   @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate writeDateFrom,
   @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate writeDateTo,
   @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
  return ResponseEntity.ok(ApiResponse.ok(service.search(u.getUserId(),kind,state,paymentId,businessQuery,writeDateFrom,writeDateTo,page,size)));
 }
 @PostMapping("/payments/{paymentId}/tax-documents")
 public ResponseEntity<ApiResponse<InternalTaxService.View>> create(@AuthenticationPrincipal CustomUserDetails u,@PathVariable Long paymentId,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody InternalTaxRequests.Draft body){return ResponseEntity.ok(ApiResponse.ok(service.create(u.getUserId(),paymentId,key,body)));}
 @GetMapping("/payments/{paymentId}/tax-documents")
 public ResponseEntity<ApiResponse<java.util.List<InternalTaxService.View>>> list(@AuthenticationPrincipal CustomUserDetails u,@PathVariable Long paymentId){return ResponseEntity.ok(ApiResponse.ok(service.list(u.getUserId(),paymentId)));}
 @GetMapping("/tax-documents/{id}")
 public ResponseEntity<ApiResponse<InternalTaxService.View>> read(@AuthenticationPrincipal CustomUserDetails u,@PathVariable Long id){return ResponseEntity.ok(ApiResponse.ok(service.read(u.getUserId(),id)));}
 @PostMapping("/tax-documents/{id}/reviews")
 public ResponseEntity<ApiResponse<InternalTaxService.View>> review(@AuthenticationPrincipal CustomUserDetails u,@PathVariable Long id,@Valid @RequestBody InternalTaxRequests.Review body){return ResponseEntity.ok(ApiResponse.ok(service.review(u.getUserId(),id,body)));}
}
