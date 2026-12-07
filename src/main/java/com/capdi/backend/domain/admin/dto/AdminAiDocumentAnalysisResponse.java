package com.capdi.backend.domain.admin.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Builder
public class AdminAiDocumentAnalysisResponse {
    private Long userId;
    private Long fileId;
    private String documentType;
    private long reviewVersion;
    private long ocrRevision;
    private LocalDateTime analyzedAt;
    private Status status;
    private String provider;
    private List<FieldSuggestion> fields;

    public enum Status { NOT_CONFIGURED, NOT_NEEDED, INPUT_TOO_LARGE, COMPLETED, FAILED }
    public enum EvidenceStatus { VERIFIED, REJECTED, UNVERIFIABLE }

    @Getter
    @Builder
    public static class FieldSuggestion {
        private String field;
        private String value;
        private String evidence;
        private EvidenceStatus evidenceStatus;
        private String comparisonStatus;
    }
}
