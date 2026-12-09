package com.capdi.backend.domain.admin.dto;

import com.capdi.backend.domain.expert.entity.BusinessVerification;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

/** Read-only summary of a persisted NTS verification; never contains source identifiers or raw data. */
@Getter
@Builder
public class AdminExpertNtsVerificationResponse {
    private BusinessVerification.ExecutionStatus executionStatus;
    private BusinessVerification.Kind kind;
    private com.capdi.backend.domain.expert.dto.NtsBusinessResult.Authenticity authenticity;
    private com.capdi.backend.domain.expert.dto.NtsBusinessResult.BusinessState businessState;
    private com.capdi.backend.domain.expert.dto.NtsBusinessResult.Failure failure;
    private BusinessVerification.Validity validity;
    private Long fileId;
    private long ocrRevision;
    private long inputRevision;
    private boolean statusLookupPerformed;
    private LocalDateTime requestedAt;
    private LocalDateTime completedAt;

    public static AdminExpertNtsVerificationResponse from(BusinessVerification row, boolean current) {
        return AdminExpertNtsVerificationResponse.builder()
                .executionStatus(row.getExecutionStatus())
                .kind(row.getKind())
                .authenticity(row.getAuthenticity())
                .businessState(row.getBusinessState())
                .failure(row.getFailure())
                .validity(current ? BusinessVerification.Validity.CURRENT : BusinessVerification.Validity.STALE)
                .fileId(row.getFileId())
                .ocrRevision(row.getOcrRevision())
                .inputRevision(row.getInputRevision())
                .statusLookupPerformed(row.isStatusLookupPerformed())
                .requestedAt(row.getRequestedAt())
                .completedAt(row.getCompletedAt())
                .build();
    }
}
