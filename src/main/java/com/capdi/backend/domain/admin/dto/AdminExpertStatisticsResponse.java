package com.capdi.backend.domain.admin.dto;

import lombok.Builder;
import lombok.Getter;

/** Whole-table expert verification counts for the administrator dashboard. */
@Getter
@Builder
public class AdminExpertStatisticsResponse {
    private long totalExperts;
    private long notSubmittedCount;
    private long pendingCount;
    private long approvedCount;
    private long rejectedCount;
}
