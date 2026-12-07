package com.capdi.backend.domain.admin.service;

import com.capdi.backend.domain.admin.ai.AiDocumentFieldExtractor;
import com.capdi.backend.domain.admin.dto.AdminAiDocumentAnalysisResponse;
import com.capdi.backend.domain.admin.dto.AdminAiDocumentAnalysisResponse.EvidenceStatus;
import com.capdi.backend.domain.admin.dto.AdminAiDocumentAnalysisResponse.FieldSuggestion;
import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse;
import com.capdi.backend.domain.expert.entity.ExpertFile;
import com.capdi.backend.domain.expert.entity.OcrStatusEnum;
import com.capdi.backend.domain.expert.repository.ExpertFileRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AdminAiDocumentAnalysisService {
    private static final int MAX_SUGGESTIONS = 20;
    private static final int MAX_VALUE_LENGTH = 200;
    private static final int MAX_EVIDENCE_LENGTH = 300;
    private static final int MAX_OCR_TEXT_LENGTH = 100_000;
    private static final Pattern FIELD = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,49}");
    private final AdminDocumentVerificationService ruleAnalysis;
    private final ExpertFileRepository files;
    private final ObjectProvider<AiDocumentFieldExtractor> extractors;
    @org.springframework.beans.factory.annotation.Value("${capdi.ocr.ai.enabled:false}")
    private boolean aiEnabled;

    @Transactional
    public AdminAiDocumentAnalysisResponse analyze(Long userId, Long fileId, Long expectedVersion) {
        AdminDocumentVerificationResponse rules = ruleAnalysis.analyze(userId, fileId, expectedVersion);
        ExpertFile file = files.findById(fileId).orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
        var base = AdminAiDocumentAnalysisResponse.builder().userId(userId).fileId(fileId)
                .documentType(rules.getDocumentType()).reviewVersion(rules.getReviewVersion())
                .ocrRevision(rules.getOcrRevision()).analyzedAt(LocalDateTime.now()).fields(List.of());
        if (file.getOcrStatus() != OcrStatusEnum.SUCCEEDED || !StringUtils.hasText(file.getOcrRawText())) {
            return base.status(AdminAiDocumentAnalysisResponse.Status.NOT_NEEDED).provider("none").build();
        }
        if (file.getOcrRawText().length() > MAX_OCR_TEXT_LENGTH) {
            return base.status(AdminAiDocumentAnalysisResponse.Status.INPUT_TOO_LARGE).provider("none").build();
        }
        List<String> fieldsToReview = rules.getFields().stream()
                .filter(field -> field.getExtractionStatus() == AdminDocumentVerificationResponse.ExtractionStatus.NOT_FOUND
                        || field.getExtractionStatus() == AdminDocumentVerificationResponse.ExtractionStatus.AMBIGUOUS)
                .map(AdminDocumentVerificationResponse.FieldResult::getField).toList();
        if (fieldsToReview.isEmpty()) {
            return base.status(AdminAiDocumentAnalysisResponse.Status.NOT_NEEDED).provider("none").build();
        }
        if (!aiEnabled) {
            return base.status(AdminAiDocumentAnalysisResponse.Status.NOT_CONFIGURED).provider("none").build();
        }
        String ocrText = file.getOcrRawText();
        try {
            AiDocumentFieldExtractor extractor = extractors.orderedStream().filter(AiDocumentFieldExtractor::isAvailable)
                    .findFirst().orElse(null);
            if (extractor == null) {
                return base.status(AdminAiDocumentAnalysisResponse.Status.NOT_CONFIGURED).provider("none").build();
            }
            List<AiDocumentFieldExtractor.Suggestion> raw = extractor.extract(
                    rules.getDocumentType(), ocrText, fieldsToReview);
            if (raw == null || raw.isEmpty()) {
                return base.status(AdminAiDocumentAnalysisResponse.Status.COMPLETED)
                        .provider(extractor.getClass().getSimpleName()).build();
            }
            List<FieldSuggestion> validated = validate(raw, rules, file.getOcrRawText(), fieldsToReview);
            return base.status(AdminAiDocumentAnalysisResponse.Status.COMPLETED)
                    .provider(extractor.getClass().getSimpleName()).fields(validated).build();
        } catch (RuntimeException ignored) {
            // Do not log provider exceptions: SDK errors can contain request text or credentials.
            return base.status(AdminAiDocumentAnalysisResponse.Status.FAILED).provider("configured-provider").build();
        }
    }

    private List<FieldSuggestion> validate(List<AiDocumentFieldExtractor.Suggestion> suggestions,
                                           AdminDocumentVerificationResponse rules, String ocrText,
                                           List<String> allowedFields) {
        List<FieldSuggestion> result = new ArrayList<>();
        Set<String> allowed = Set.copyOf(allowedFields);
        for (var candidate : suggestions.stream().limit(MAX_SUGGESTIONS).toList()) {
            if (candidate == null || !StringUtils.hasText(candidate.field()) || !FIELD.matcher(candidate.field()).matches()) continue;
            boolean fieldAllowed = allowed.contains(candidate.field());
            String value = bounded(candidate.value(), MAX_VALUE_LENGTH);
            String evidence = bounded(candidate.evidence(), MAX_EVIDENCE_LENGTH);
            boolean evidenceInSource = StringUtils.hasText(evidence) && ocrText.contains(evidence);
            boolean valueInEvidence = StringUtils.hasText(value) && evidenceInSource
                    && normalize(evidence).contains(normalize(value));
            var rule = rules.getFields().stream().filter(field -> field.getField().equals(candidate.field())).findFirst().orElse(null);
            String comparison = "UNVERIFIABLE";
            boolean ambiguous = rule != null && rule.getExtractionStatus()
                    == AdminDocumentVerificationResponse.ExtractionStatus.AMBIGUOUS;
            if (fieldAllowed && valueInEvidence && !ambiguous && rule != null && StringUtils.hasText(rule.getSubmittedValue())) {
                comparison = normalize(value).equals(normalize(rule.getSubmittedValue())) ? "MATCH" : "MISMATCH";
            }
            EvidenceStatus status = !fieldAllowed || !valueInEvidence ? EvidenceStatus.REJECTED
                    : comparison.equals("UNVERIFIABLE") || ambiguous ? EvidenceStatus.UNVERIFIABLE : EvidenceStatus.VERIFIED;
            result.add(FieldSuggestion.builder().field(candidate.field())
                    .value(status == EvidenceStatus.REJECTED ? null : value)
                    .evidence(evidenceInSource ? evidence : null)
                    .evidenceStatus(status).comparisonStatus(comparison).build());
        }
        return List.copyOf(result);
    }

    private String bounded(String value, int max) {
        if (value == null) return null;
        String clean = value.replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", " ").strip();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }

    private String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).replaceAll("\\s+", " ").strip().toLowerCase();
    }
}
