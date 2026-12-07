package com.capdi.backend.domain.admin.controller;

import com.capdi.backend.domain.admin.dto.AdminExpertBusinessInfoResponse;
import com.capdi.backend.domain.admin.dto.AdminExpertCertificateResponse;
import com.capdi.backend.domain.admin.dto.AdminExpertDetailResponse;
import com.capdi.backend.domain.admin.dto.AdminExpertSummaryResponse;
import com.capdi.backend.domain.admin.dto.AdminExpertStatisticsResponse;
import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse;
import com.capdi.backend.domain.admin.dto.AdminAiDocumentAnalysisResponse;
import com.capdi.backend.domain.admin.dto.AdminExpertVerificationStatusRequest;
import com.capdi.backend.domain.admin.entity.AdminLog;
import com.capdi.backend.domain.admin.service.AdminExpertService;
import com.capdi.backend.domain.admin.service.AdminAiDocumentAnalysisService;
import com.capdi.backend.domain.expert.entity.VerificationStatusEnum;
import com.capdi.backend.domain.expert.service.ExpertFileService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 관리자용 전문가 관리 API 컨트롤러
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/experts")
@Tag(name = "Admin Expert", description = "관리자 전문가 관리 API")
public class AdminExpertController {
    private final AdminExpertService adminExpertService;
    private final AdminAiDocumentAnalysisService aiDocumentAnalysisService;

    @GetMapping("/statistics")
    @Operation(summary = "전체 전문가 인증 통계", description = "전체 전문가 프로필의 현재 인증 상태별 건수를 조회한다.")
    public ResponseEntity<ApiResponse<AdminExpertStatisticsResponse>> getStatistics() {
        return ResponseEntity.ok(ApiResponse.ok(adminExpertService.getStatistics()));
    }

    /**
     * 전문가 목록 조회
     */
    @GetMapping
    @Operation(summary = "전문가 목록 조회", description = "관리자 페이지에서 전문가 목록을 조회한다.")

    public ResponseEntity<ApiResponse<List<AdminExpertSummaryResponse>>> getExperts(
            @RequestParam(required = false) VerificationStatusEnum status,
            @RequestParam(required = false) String keyword,
            @ParameterObject @PageableDefault(size = 20, sort = {"createdAt", "id"}, direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok("전문가 목록 조회에 성공했습니다.", adminExpertService.getExperts(status, keyword))
        );
    }

    /**
     * 전문가 상세 조회
     */
    @GetMapping("/{userId}")
    @Operation(summary = "전문가 상세 조회", description = "특정 전문가의 상세 정보를 조회한다.")

    public ResponseEntity<ApiResponse<AdminExpertDetailResponse>> getExpert(@PathVariable Long userId) {
        return ResponseEntity.ok(
                ApiResponse.ok("전문가 상세 조회에 성공했습니다.", adminExpertService.getExpert(userId))
        );
    }

    /**
     * 전문가 자격증 목록 조회
     */
    @GetMapping("/{userId}/certificates")
    @Operation(summary = "전문가 자격증 조회", description = "전문가의 자격증 목록을 조회한다.")

    public ResponseEntity<ApiResponse<List<AdminExpertCertificateResponse>>> getCertificates(
            @PathVariable Long userId
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok("전문가 자격증 조회에 성공했습니다.", adminExpertService.getCertificates(userId))
        );
    }

    /**
     * 전문가 사업자등록 정보 조회
     */
    @GetMapping("/{userId}/business-registration-info")
    @Operation(summary = "전문가 사업자등록 정보 조회", description = "전문가의 사업자등록 정보를 조회한다.")

    public ResponseEntity<ApiResponse<AdminExpertBusinessInfoResponse>> getBusinessRegistrationInfo(
            @PathVariable Long userId
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(
                        "전문가 사업자등록 정보 조회에 성공했습니다.",
                        adminExpertService.getBusinessRegistrationInfo(userId)
                )
        );
    }

    /**
     * 전문가 승인 상태 변경
     */
    @PatchMapping("/{userId}/verification-status")
    @Operation(summary = "전문가 승인 상태 변경", description = "관리자가 전문가 승인 상태를 변경한다.")

    public ResponseEntity<ApiResponse<AdminExpertDetailResponse>> updateVerificationStatus(
            @AuthenticationPrincipal CustomUserDetails admin,
            @PathVariable Long userId,
            @RequestBody @Valid AdminExpertVerificationStatusRequest request
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(
                        "전문가 승인 상태 변경에 성공했습니다.",
                        adminExpertService.updateVerificationStatus(
                                admin.getUserId(), userId, request.getVerificationStatus(), request.getRejectReason(), request.getExpectedVersion())
                )
        );
    }

    @GetMapping("/{userId}/verification-history")
    @Operation(summary = "전문가 심사 이력 조회")
    public ResponseEntity<ApiResponse<Page<AdminLog>>> getVerificationHistory(
            @PathVariable Long userId,
            @ParameterObject @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ResponseEntity.ok(ApiResponse.ok(adminExpertService.getVerificationHistory(userId, pageable)));
    }

    @GetMapping("/{userId}/files/{fileId}/document-verification")
    @Operation(summary = "전문가 제출 문서 OCR 구조화 및 입력값 대조",
            description = "현재 신청본에 연결된 파일만 최신 OCR revision과 대조하며 자동 승인 판단을 하지 않는다.")
    public ResponseEntity<ApiResponse<AdminDocumentVerificationResponse>> getDocumentVerification(
            @PathVariable Long userId, @PathVariable Long fileId, @RequestParam Long expectedVersion) {
        return ResponseEntity.ok(ApiResponse.ok(
                adminExpertService.getDocumentVerification(userId, fileId, expectedVersion)));
    }

    @PostMapping("/{userId}/files/{fileId}/document-verification/ai-assist")
    @Operation(summary = "전문가 제출 문서 AI 보조 구조화",
            description = "관리자가 명시적으로 요청한 경우에만 선택 Provider를 사용한다. 자동 승인·반려를 수행하지 않는다.")
    public ResponseEntity<ApiResponse<AdminAiDocumentAnalysisResponse>> analyzeDocumentWithAi(
            @PathVariable Long userId, @PathVariable Long fileId, @RequestParam Long expectedVersion) {
        return ResponseEntity.ok(ApiResponse.ok(
                aiDocumentAnalysisService.analyze(userId, fileId, expectedVersion)));
    }

    @GetMapping("/{userId}/files/{fileId}/download")
    @Operation(summary = "전문가 제출 서류 원본 다운로드",
            description = "전문가 회원 ID와 자격증 또는 사업자등록 정보에서 조회한 fileId로 원본 파일을 다운로드한다.")
    public ResponseEntity<Resource> downloadDocument(@AuthenticationPrincipal CustomUserDetails admin,
                                                     @PathVariable Long userId, @PathVariable Long fileId,
                                                     @RequestParam(required = false) Long expectedVersion) {
        ExpertFileService.DocumentDownload file = adminExpertService.downloadReviewDocument(
                admin.getUserId(), userId, fileId, expectedVersion);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.originalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.mimeType()))
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, HttpHeaders.CONTENT_DISPOSITION)
                .body(file.resource());
    }
}
