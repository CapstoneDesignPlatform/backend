package com.capdi.backend.domain.announcement.controller;

import com.capdi.backend.domain.announcement.service.AnnouncementService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.jwt.JwtUtil;
import com.capdi.backend.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Manual stage advancement without creating payment records; ownership checks still apply. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/announcements")
@Profile({"local", "test", "prod"})
public class AnnouncementTestController {

    private final AnnouncementService announcementService;
    private final JwtUtil jwtUtil;

    @PatchMapping("/{announcementCode}/test/start-diagnosis")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<ApiResponse<Void>> startDiagnosisForMember(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode) {
        announcementService.startDiagnosisForTest(userDetails.getUserId(), announcementCode);
        return ResponseEntity.ok(ApiResponse.ok("Test announcement advanced to step 4.", null));
    }

    @PatchMapping("/guest/{announcementCode}/test/start-diagnosis")
    public ResponseEntity<ApiResponse<Void>> startDiagnosisForGuest(
            @PathVariable String announcementCode,
            @RequestHeader(value = "X-Phone-Token", required = false) String phoneToken) {
        announcementService.startGuestDiagnosisForTest(
                announcementCode, jwtUtil.getVerifiedPhone(phoneToken));
        return ResponseEntity.ok(ApiResponse.ok("Test announcement advanced to step 4.", null));
    }
}
