package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverableRevisionRequest;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDateTime;

public record ServiceRevisionRequestResponse(
        Long id,
        @JsonProperty("deliverable_id") Long deliverableId,
        String message,
        String status,
        @JsonProperty("requester_type") String requesterType,
        @JsonProperty("replacement_deliverable_id") Long replacementDeliverableId,
        @JsonProperty("requested_at") LocalDateTime requestedAt,
        @JsonProperty("resolved_at") LocalDateTime resolvedAt
) {
    public static ServiceRevisionRequestResponse from(AnnouncementDeliverableRevisionRequest request) {
        return new ServiceRevisionRequestResponse(
                request.getId(), request.getDeliverable().getId(), request.getMessage(), request.getStatus().name(),
                request.getRequesterType().name(),
                request.getReplacementDeliverable() == null ? null : request.getReplacementDeliverable().getId(),
                request.getCreatedAt(), request.getResolvedAt());
    }
}
