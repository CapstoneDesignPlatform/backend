package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverable;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDateTime;

public record ServiceDeliverableResponse(
        Long id,
        @JsonProperty("file_id") Long fileId,
        @JsonProperty("original_name") String originalName,
        @JsonProperty("mime_type") String mimeType,
        Long size,
        @JsonProperty("document_type") String documentType,
        @JsonProperty("uploaded_at") LocalDateTime uploadedAt,
        @JsonProperty("download_url") String downloadUrl
) {
    public static ServiceDeliverableResponse from(AnnouncementDeliverable deliverable, String downloadUrl) {
        var file = deliverable.getFile();
        return new ServiceDeliverableResponse(
                deliverable.getId(), file.getId(), file.getOriginalName(), file.getMimeType().getMimeType(),
                file.getFileSize(), deliverable.getDocumentType().name(), deliverable.getCreatedAt(), downloadUrl);
    }
}
