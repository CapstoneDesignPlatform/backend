package com.capdi.backend.domain.jobpost.controller;

import com.capdi.backend.domain.jobpost.dto.JobPostDetailResponse;
import com.capdi.backend.domain.jobpost.dto.JobPostResponse;
import com.capdi.backend.domain.jobpost.service.JobPostService;
import com.capdi.backend.domain.announcement.dto.ServiceCompletionRequest;
import com.capdi.backend.domain.announcement.dto.ServiceDeliverableResponse;
import com.capdi.backend.domain.announcement.dto.ServiceProgressResponse;
import com.capdi.backend.domain.announcement.dto.ServiceRevisionRequestResponse;
import com.capdi.backend.domain.announcement.service.AnnouncementServiceProgressService;
import com.capdi.backend.domain.expert.service.ExpertFileService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.response.ApiResponse;
import com.capdi.backend.global.response.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/expert/job-posts")
public class ExpertJobPostController {

    private final JobPostService jobPostService;
    private final AnnouncementServiceProgressService progressService;

    // 전문가가 입찰 가능한 잡포스트 목록을 페이지 단위로 조회한다.
    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<JobPostResponse>>> getExpertJobPosts(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "posted_at_desc") String sort
    ) {
        return ResponseEntity.ok(ApiResponse.ok(jobPostService.getExpertJobPosts(userDetails.getUserId(), page, size, sort)));
    }

    // 전문가가 공고 코드로 공고(Announcement) 상세 정보를 조회한다.
    @GetMapping("/{announcementCode}")
    public ResponseEntity<ApiResponse<JobPostDetailResponse>> getJobPostDetail(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode
    ) {
        return ResponseEntity.ok(ApiResponse.ok(jobPostService.getExpertJobPostDetail(userDetails.getUserId(), announcementCode)));
    }

    @PostMapping(value = "/{announcementCode}/deliverables", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<List<ServiceDeliverableResponse>>> uploadDeliverables(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode,
            @RequestParam("files") List<MultipartFile> files,
            @RequestParam(value = "types", required = false) List<String> types) {
        return ResponseEntity.status(201).body(ApiResponse.ok(progressService.uploadForExpert(
                userDetails.getUserId(), announcementCode, files, types)));
    }

    @GetMapping("/{announcementCode}/deliverables")
    public ResponseEntity<ApiResponse<List<ServiceDeliverableResponse>>> getDeliverables(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.listForExpert(
                userDetails.getUserId(), announcementCode)));
    }

    @PutMapping(value = "/{announcementCode}/deliverables/{deliverableId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ServiceDeliverableResponse>> replaceDeliverable(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode,
            @PathVariable Long deliverableId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "type", required = false) String type) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.replaceForExpert(
                userDetails.getUserId(), announcementCode, deliverableId, file, type)));
    }

    @DeleteMapping("/{announcementCode}/deliverables/{deliverableId}")
    public ResponseEntity<ApiResponse<ServiceDeliverableResponse>> deleteDraftDeliverable(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode,
            @PathVariable Long deliverableId) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.deleteDraftForExpert(
                userDetails.getUserId(), announcementCode, deliverableId)));
    }

    @GetMapping("/{announcementCode}/deliverables/{deliverableId}/revision-requests")
    public ResponseEntity<ApiResponse<List<ServiceRevisionRequestResponse>>> getRevisionRequests(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode,
            @PathVariable Long deliverableId) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.revisionHistoryForExpert(
                userDetails.getUserId(), announcementCode, deliverableId)));
    }

    @GetMapping("/{announcementCode}/deliverables/{deliverableId}/download")
    public ResponseEntity<Resource> downloadDeliverable(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode,
            @PathVariable Long deliverableId) {
        return download(progressService.downloadForExpert(
                userDetails.getUserId(), announcementCode, deliverableId));
    }

    @PatchMapping("/{announcementCode}/service-completion")
    public ResponseEntity<ApiResponse<ServiceProgressResponse>> completeService(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String announcementCode,
            @RequestBody @Valid ServiceCompletionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(progressService.completeService(
                userDetails.getUserId(), announcementCode, request)));
    }

    private ResponseEntity<Resource> download(ExpertFileService.DocumentDownload document) {
        String filename = URLEncoder.encode(document.originalName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(document.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .body(document.resource());
    }
}
