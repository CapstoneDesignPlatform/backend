package com.capdi.backend.domain.client.controller;

import com.capdi.backend.domain.client.dto.ClientAnnouncementFileResponse;
import com.capdi.backend.domain.client.service.ClientAnnouncementFileService;
import com.capdi.backend.global.jwt.CustomUserDetails;
import com.capdi.backend.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

@RestController
@RequiredArgsConstructor
@RequestMapping("/client/announcement-files")
@PreAuthorize("hasRole('CLIENT')")
public class ClientAnnouncementFileController {
    private final ClientAnnouncementFileService service;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ClientAnnouncementFileResponse>> upload(
            @AuthenticationPrincipal CustomUserDetails user,
            @RequestPart("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(service.upload(user.getUserId(), file)));
    }

    @GetMapping("/{fileId}/download")
    public ResponseEntity<Resource> download(@AuthenticationPrincipal CustomUserDetails user,
                                               @PathVariable Long fileId) {
        var file = service.download(user.getUserId(), fileId);
        String safeName = file.originalName().replaceAll("[\\p{Cntrl}/\\\\]", "_");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.mimeType()))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(safeName, StandardCharsets.UTF_8).build().toString())
                .body(file.resource());
    }

    @DeleteMapping("/{fileId}")
    public ResponseEntity<ApiResponse<Void>> delete(@AuthenticationPrincipal CustomUserDetails user,
                                                     @PathVariable Long fileId) {
        service.deleteUnattached(user.getUserId(), fileId);
        return ResponseEntity.ok(ApiResponse.<Void>ok("File deleted.", null));
    }
}
