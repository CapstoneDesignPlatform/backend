package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDateTime;

public record ServiceProgressResponse(
        @JsonProperty("announcement_code") String announcementCode,
        @JsonProperty("progress_step") int progressStep,
        @JsonProperty("progress_step_label") String progressStepLabel,
        @JsonProperty("service_completion_note") String serviceCompletionNote,
        @JsonProperty("service_completed_at") LocalDateTime serviceCompletedAt,
        @JsonProperty("service_received_at") LocalDateTime serviceReceivedAt
) {
    public static ServiceProgressResponse from(Announcement announcement) {
        var step = announcement.getProgressStep();
        return new ServiceProgressResponse(announcement.getAnnouncementCode(), step.getStepNumber(), step.getLabel(),
                announcement.getServiceCompletionNote(), announcement.getServiceCompletedAt(),
                announcement.getServiceReceivedAt());
    }
}
