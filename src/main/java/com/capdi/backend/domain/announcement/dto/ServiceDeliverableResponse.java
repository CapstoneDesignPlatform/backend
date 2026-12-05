package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverable;
import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverableRevisionRequest;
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
        @JsonProperty("download_url") String downloadUrl,
        @JsonProperty("review_status") String reviewStatus,
        @JsonProperty("revision_no") int revisionNo,
        @JsonProperty("replaces_deliverable_id") Long replacesDeliverableId,
        @JsonProperty("latest_revision_request") ServiceRevisionRequestResponse latestRevisionRequest
) {
    public static ServiceDeliverableResponse from(
            AnnouncementDeliverable deliverable,
            String downloadUrl,
            AnnouncementDeliverableRevisionRequest latestRevisionRequest) {
        var file = deliverable.getFile();
        return new ServiceDeliverableResponse(
                deliverable.getId(), file.getId(), file.getOriginalName(), file.getMimeType().getMimeType(),
                file.getFileSize(), deliverable.getDocumentType().name(), deliverable.getCreatedAt(), downloadUrl,
                deliverable.getReviewStatus().name(), deliverable.getRevisionNo(),
                deliverable.getReplaces() == null ? null : deliverable.getReplaces().getId(),
                latestRevisionRequest == null ? null : ServiceRevisionRequestResponse.from(latestRevisionRequest));
    }
}
