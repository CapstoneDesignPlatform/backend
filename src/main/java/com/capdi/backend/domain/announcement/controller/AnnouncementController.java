package com.capdi.backend.domain.announcement.controller;

import com.capdi.backend.domain.announcement.dto.AnnouncementCreateRequest;
import com.capdi.backend.domain.announcement.dto.AnnouncementCreateResponse;
import com.capdi.backend.domain.announcement.dto.AnnouncementDetailResponse;
import com.capdi.backend.domain.announcement.dto.ClientAnnouncementListResponse;
import com.capdi.backend.domain.announcement.dto.GuestAnnouncementCreateRequest;
import com.capdi.backend.domain.announcement.service.AnnouncementService;
import com.capdi.backend.domain.client.dto.ClientInfoRequest;
import com.capdi.backend.domain.client.dto.ClientInfoResponse;
import com.capdi.backend.domain.client.service.ClientService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.jwt.JwtUtil;
import com.capdi.backend.domain.announcement.dto.AnnouncementResponse;
import java.util.List;
import com.capdi.backend.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/announcements")
@Tag(name = "Announcement", description = "의뢰 공고 API")
public class AnnouncementController {

    private final AnnouncementService announcementService;
    private final ClientService clientService;
    private final JwtUtil jwtUtil;

    @PostMapping
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "회원 공고 등록", description = "로그인한 회원의 기업 정보를 사용합니다. 기업 정보가 없으면 먼저 등록해야 합니다.")
    public ResponseEntity<ApiResponse<AnnouncementCreateResponse>> createAnnouncement(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestBody @Valid AnnouncementCreateRequest request) {

        AnnouncementCreateResponse response =
                announcementService.createAnnouncement(request, userDetails.getUserId());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("의뢰가 성공적으로 등록되었습니다.", response));
    }

    @PostMapping("/guest")
    @Operation(summary = "비회원 공고 등록", description = "기업 정보(clientInfo)와 공고 정보(announcement)를 함께 저장합니다.")
    public ResponseEntity<ApiResponse<AnnouncementCreateResponse>> createGuestAnnouncement(
            @RequestBody @Valid GuestAnnouncementCreateRequest request,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {

        AnnouncementCreateResponse response =
                announcementService.createGuestAnnouncement(request, jwtUtil.getVerifiedPhone(phoneToken));

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("의뢰가 성공적으로 등록되었습니다.", response));
    }

    @GetMapping("/guest")
    @Operation(summary = "내 비회원 공고 목록", description = "X-Phone-Token 의 번호로 등록된 비회원 공고를 최신순으로 반환합니다.")
    public ResponseEntity<ApiResponse<List<AnnouncementResponse>>> getGuestAnnouncements(
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {
        return ResponseEntity.ok(ApiResponse.ok(
                announcementService.getGuestAnnouncements(jwtUtil.getVerifiedPhone(phoneToken))));
    }

    @GetMapping("/{announcementCode}")
    @Operation(summary = "의뢰 코드로 공고 조회", description = "회원 공고는 누구나, 비회원 공고는 X-Phone-Token 의 번호가 의뢰 연락처와 일치할 때만 조회됩니다.")
    public ResponseEntity<ApiResponse<AnnouncementDetailResponse>> getAnnouncementByCode(
            @PathVariable String announcementCode,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {

        AnnouncementDetailResponse response =
                announcementService.getAnnouncementByCode(announcementCode, phoneToken);

        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    @PutMapping("/guest/{announcementCode}/client-info")
    @Operation(summary = "비회원 기업정보 수정", description = "마감 전 비회원 공고의 기업정보를 수정합니다. 휴대폰 인증 토큰(X-Phone-Token)이 필요하며 연락처는 요청값이 아닌 인증된 번호가 유지됩니다. 입찰 접수 후에는 필수 기업정보를 비울 수 없습니다.")
    public ResponseEntity<ApiResponse<ClientInfoResponse>> updateGuestClientInfo(
            @PathVariable String announcementCode,
            @RequestBody @Valid ClientInfoRequest request,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {
        ClientInfoResponse response = clientService.updateGuestClientInfo(announcementCode, request, jwtUtil.getVerifiedPhone(phoneToken));
        return ResponseEntity.ok(ApiResponse.ok("기업 정보가 수정되었습니다.", response));
    }

    @PatchMapping("/guest/{announcementCode}/close")
    @Operation(summary = "비회원 공고 마감", description = "공고 코드로 비회원 공고를 마감합니다. 기업정보가 완성되어 있고 입찰이 있어야 합니다.")
    public ResponseEntity<ApiResponse<Void>> closeGuestAnnouncement(
            @PathVariable String announcementCode,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {
        announcementService.closeGuestAnnouncement(announcementCode, jwtUtil.getVerifiedPhone(phoneToken));
        return ResponseEntity.ok(ApiResponse.ok("공고가 마감되었습니다.", null));
    }

    @PatchMapping("/{announcementCode}/close")
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "회원 공고 마감", description = "기업정보가 완성된 경우에만 마감 가능합니다.")
    public ResponseEntity<ApiResponse<Void>> closeAnnouncement(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode) {

        announcementService.closeAnnouncement(userDetails.getUserId(), announcementCode);
        return ResponseEntity.ok(ApiResponse.ok("공고가 마감되었습니다.", null));
    }

    @GetMapping("/my")
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "마이페이지 의뢰 목록 조회", description = "현재 진행중인 의뢰 1건과 과거 의뢰 내역을 반환합니다.")
    public ResponseEntity<ApiResponse<ClientAnnouncementListResponse>> getClientAnnouncements(
            @AuthenticationPrincipal CustomUserDetails userDetails) {

        ClientAnnouncementListResponse response =
                announcementService.getClientAnnouncements(userDetails.getUserId());

        return ResponseEntity.ok(ApiResponse.ok(response));
    }
}
