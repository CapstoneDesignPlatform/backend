package com.capdi.backend.domain.admin.dto;

import com.capdi.backend.domain.expert.entity.OcrStatusEnum;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Builder
public class AdminDocumentVerificationResponse {
    private Long userId;
    private Long fileId;
    private String documentType;
    private long reviewVersion;
    private long ocrRevision;
    private OcrStatusEnum ocrStatus;
    private LocalDateTime analyzedAt;
    private OverallStatus overallStatus;
    private boolean requiresHumanReview;
    private List<FieldResult> fields;

    public enum OverallStatus { REVIEW_REQUIRED, NO_DISCREPANCY_FOUND, INSUFFICIENT_EVIDENCE }
    public enum ExtractionStatus { VALUE_FOUND, NOT_FOUND, AMBIGUOUS, UNAVAILABLE }
    public enum ComparisonStatus { MATCH, MISMATCH, MISSING, UNVERIFIABLE }

    @Getter
    @Builder
    public static class FieldResult {
        private String field;
        private String label;
        private ExtractionStatus extractionStatus;
        private String extractedValue;
        private String submittedValue;
        private ComparisonStatus comparisonStatus;
        private List<Candidate> candidates;
    }

    @Getter
    @Builder
    public static class Candidate {
        private String value;
        private boolean valid;
        private String reason;
        private int lineNumber;
        private String evidence;
    }
}
