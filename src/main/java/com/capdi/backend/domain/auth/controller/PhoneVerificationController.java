package com.capdi.backend.domain.auth.controller;

import com.capdi.backend.domain.auth.dto.PhoneSendRequest;
import com.capdi.backend.domain.auth.dto.PhoneVerifyRequest;
import com.capdi.backend.domain.auth.dto.PhoneVerifyResponse;
import com.capdi.backend.domain.auth.service.PhoneVerificationService;
import com.capdi.backend.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/auth/phone")
@Tag(name = "Auth", description = "인증 API")
public class PhoneVerificationController {

    private final PhoneVerificationService service;

    @PostMapping("/send")
    @Operation(summary = "휴대폰 인증번호 발송", description = "알림톡으로 6자리 인증번호 발송")
    public ResponseEntity<ApiResponse<Void>> send(@Valid @RequestBody PhoneSendRequest request,
                                                  HttpServletRequest http) {
        service.send(request.phone(), request.purpose(), http.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.ok("인증번호를 발송했습니다."));
    }

    @PostMapping("/verify")
    @Operation(summary = "휴대폰 인증번호 확인", description = "성공 시 phoneToken(2시간) 반환. 비회원 API에 X-Phone-Token 헤더로 전달")
    public ResponseEntity<ApiResponse<PhoneVerifyResponse>> verify(@Valid @RequestBody PhoneVerifyRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("휴대폰 인증 성공.", service.verify(request.phone(), request.code())));
    }
}
