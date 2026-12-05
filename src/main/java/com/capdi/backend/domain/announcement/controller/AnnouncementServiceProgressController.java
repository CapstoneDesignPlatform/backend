package com.capdi.backend.domain.announcement.controller;

import com.capdi.backend.domain.announcement.dto.ServiceDeliverableResponse;
import com.capdi.backend.domain.announcement.dto.ServiceProgressResponse;
import com.capdi.backend.domain.announcement.dto.ServiceRevisionRequestInput;
import com.capdi.backend.domain.announcement.dto.ServiceRevisionRequestResponse;
import com.capdi.backend.domain.announcement.service.AnnouncementServiceProgressService;
import com.capdi.backend.domain.expert.service.ExpertFileService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.jwt.JwtUtil;
import com.capdi.backend.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/announcements")
public class AnnouncementServiceProgressController {
    private final AnnouncementServiceProgressService progressService;
    private final JwtUtil jwtUtil;

    @GetMapping("/{announcementCode}/deliverables")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<ApiResponse<List<ServiceDeliverableResponse>>> getMemberDeliverables(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.listForMember(
                userDetails.getUserId(), announcementCode)));
    }

    @GetMapping("/guest/{announcementCode}/deliverables")
    public ResponseEntity<ApiResponse<List<ServiceDeliverableResponse>>> getGuestDeliverables(
            @PathVariable String announcementCode,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.listForGuest(
                announcementCode, jwtUtil.getVerifiedPhone(phoneToken))));
    }

    @GetMapping("/{announcementCode}/deliverables/{deliverableId}/download")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<Resource> downloadMemberDeliverable(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode,
            @PathVariable Long deliverableId) {
        return download(progressService.downloadForMember(
                userDetails.getUserId(), announcementCode, deliverableId));
    }

    @GetMapping("/guest/{announcementCode}/deliverables/{deliverableId}/download")
    public ResponseEntity<Resource> downloadGuestDeliverable(
            @PathVariable String announcementCode,
            @PathVariable Long deliverableId,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {
        return download(progressService.downloadForGuest(
                announcementCode, deliverableId, jwtUtil.getVerifiedPhone(phoneToken)));
    }

    @PatchMapping("/{announcementCode}/service-receipt")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<ApiResponse<ServiceProgressResponse>> receiveMemberService(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.receiveAsMember(
                userDetails.getUserId(), announcementCode)));
    }

    @PatchMapping("/guest/{announcementCode}/service-receipt")
    public ResponseEntity<ApiResponse<ServiceProgressResponse>> receiveGuestService(
            @PathVariable String announcementCode,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.receiveAsGuest(
                announcementCode, jwtUtil.getVerifiedPhone(phoneToken))));
    }

    @PatchMapping("/{announcementCode}/deliverables/{deliverableId}/rejection")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<ApiResponse<ServiceRevisionRequestResponse>> rejectMemberDeliverable(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode,
            @PathVariable Long deliverableId,
            @RequestBody @Valid ServiceRevisionRequestInput request) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.rejectAsMember(
                userDetails.getUserId(), announcementCode, deliverableId, request)));
    }

    @PatchMapping("/guest/{announcementCode}/deliverables/{deliverableId}/rejection")
    public ResponseEntity<ApiResponse<ServiceRevisionRequestResponse>> rejectGuestDeliverable(
            @PathVariable String announcementCode,
            @PathVariable Long deliverableId,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken,
            @RequestBody @Valid ServiceRevisionRequestInput request) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.rejectAsGuest(
                announcementCode, deliverableId, request, jwtUtil.getVerifiedPhone(phoneToken))));
    }

    private ResponseEntity<Resource> download(ExpertFileService.DocumentDownload document) {
        String filename = URLEncoder.encode(document.originalName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(document.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .body(document.resource());
    }
}
