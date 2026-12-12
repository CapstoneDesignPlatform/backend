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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@Service
@RequiredArgsConstructor
public class AdminAiDocumentAnalysisService {
    private static final int MAX_SUGGESTIONS = 20;
    private static final int MAX_VALUE_LENGTH = 200;
    private static final int MAX_EVIDENCE_LENGTH = 300;
    private static final int MAX_OCR_TEXT_LENGTH = 100_000;
    private static final Pattern FIELD = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,49}");
    private static final Pattern BUSINESS_NUMBER_LINE = Pattern.compile("(?<!\\d)(?:\\d[\\h-]?){9}\\d(?!\\d)");
    private static final Pattern DATE_LINE = Pattern.compile(
            "(?<!\\d)(?:\\d{4}[-./]\\d{1,2}[-./]\\d{1,2}|\\d{4}\\h*년\\h*\\d{1,2}\\h*월\\h*\\d{1,2}\\h*일|\\d{8})(?!\\d)");
    private final AdminDocumentVerificationService ruleAnalysis;
    private final ExpertFileRepository files;
    private final ObjectProvider<AiDocumentFieldExtractor> extractors;
    @org.springframework.beans.factory.annotation.Value("${capdi.ocr.ai.enabled:false}")
    private boolean aiEnabled;
    @org.springframework.beans.factory.annotation.Value("${capdi.ocr.ai.external-documents-allowed:false}")
    private boolean externalDocumentsAllowed;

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
        if (!externalDocumentsAllowed) {
            return base.status(AdminAiDocumentAnalysisResponse.Status.NOT_CONFIGURED).provider("none").build();
        }
        String ocrText = file.getOcrRawText();
        String evidenceContext = relevantEvidenceContext(ocrText, fieldsToReview);
        if (!StringUtils.hasText(evidenceContext)) {
            return base.status(AdminAiDocumentAnalysisResponse.Status.NOT_NEEDED)
                    .failureCode("NO_RELEVANT_EVIDENCE").provider("none").build();
        }
        try {
            AiDocumentFieldExtractor extractor = extractors.orderedStream().filter(AiDocumentFieldExtractor::isAvailable)
                    .findFirst().orElse(null);
            if (extractor == null) {
                return base.status(AdminAiDocumentAnalysisResponse.Status.NOT_CONFIGURED).provider("none").build();
            }
            List<AiDocumentFieldExtractor.Suggestion> raw = extractor.extract(
                    rules.getDocumentType(), evidenceContext, fieldsToReview);
            if (raw == null || raw.isEmpty()) {
                return base.status(AdminAiDocumentAnalysisResponse.Status.COMPLETED)
                        .provider(extractor.getClass().getSimpleName()).build();
            }
            List<FieldSuggestion> validated = validate(raw, rules, file.getOcrRawText(), fieldsToReview);
            return base.status(AdminAiDocumentAnalysisResponse.Status.COMPLETED)
                    .provider(extractor.getClass().getSimpleName()).fields(validated).build();
        } catch (AiDocumentFieldExtractor.ProviderTimeoutException timeout) {
            return base.status(AdminAiDocumentAnalysisResponse.Status.FAILED)
                    .failureCode("TIMEOUT").provider("configured-provider").build();
        } catch (AiDocumentFieldExtractor.ProviderFailureException failure) {
            return base.status(AdminAiDocumentAnalysisResponse.Status.FAILED)
                    .failureCode(failure.getFailureCode().name()).provider("configured-provider").build();
        } catch (RuntimeException ignored) {
            // Do not log provider exceptions: SDK errors can contain request text or credentials.
            return base.status(AdminAiDocumentAnalysisResponse.Status.FAILED)
                    .failureCode("PROVIDER_ERROR").provider("configured-provider").build();
        }
    }

    /** Pass only OCR lines explicitly associated with unresolved fields, never the entire document by default. */
    private String relevantEvidenceContext(String source, List<String> fields) {
        String[] lines = source.split("\\R", -1);
        java.util.LinkedHashSet<Integer> selected = new java.util.LinkedHashSet<>();
        java.util.Map<String, Pattern> labels = new java.util.HashMap<>();
        for (String field : fields) labels.put(field, labelPattern(field));
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            for (String field : fields) {
                Pattern label = labels.get(field);
                if ((label != null && label.matcher(line).find()) || possibleValueLine(field, line)) {
                    selected.add(i);
                    if (label != null && label.matcher(line).find() && label.matcher(line).replaceFirst("").isBlank()
                            && i + 1 < lines.length) selected.add(i + 1);
                }
            }
        }
        StringBuilder context = new StringBuilder();
        for (Integer index : selected) {
            String line = lines[index].strip();
            if (line.isEmpty()) continue;
            if (line.length() > 500) line = line.substring(0, 500);
            if (context.length() + line.length() + 1 > 6_000) break;
            if (!context.isEmpty()) context.append('\n');
            context.append(line);
        }
        return context.toString();
    }

    private boolean possibleValueLine(String field, String line) {
        return switch (field) {
            case "businessNumber" -> BUSINESS_NUMBER_LINE.matcher(line).find();
            case "openingDate", "issueDate", "expiryDate" -> DATE_LINE.matcher(line).find();
            default -> false;
        };
    }

    private Pattern labelPattern(String field) {
        String labels = switch (field) {
            case "businessNumber" -> "사업자\\s*등록\\s*번호|등록\\s*번호|business\\s*(?:registration\\s*)?(?:no|number)";
            case "companyName" -> "상호(?:명)?|법인명|company\\s*name|business\\s*name";
            case "representativeName" -> "대표자(?:성명|명)?|성명\\s*\\(대표자\\)|representative\\s*name";
            case "openingDate" -> "개업(?:연월일|일자|일)|opening\\s*date";
            case "certificateName" -> "자격증명|자격명|자격증|certificate\\s*(?:name|title)";
            case "issuingAuthority" -> "발급기관|발행기관|발급처|issuer|issuing\\s*authority";
            case "issueDate" -> "발급일|취득일|issue\\s*date";
            case "expiryDate" -> "만료일|유효기간(?:\\s*종료일)?|expiry\\s*date|expiration\\s*date";
            case "certificateNumber" -> "자격번호|등록번호|인증번호|certificate\\s*(?:no|number)";
            default -> null;
        };
        if (labels == null) return null;
        try { return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:" + labels + ")(?![\\p{L}\\p{N}])"); }
        catch (PatternSyntaxException ignored) { return null; }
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
            boolean valueInEvidence = StringUtils.hasText(value) && validFieldFormat(candidate.field(), value) && evidenceInSource
                    && normalize(evidence).contains(normalize(value));
            var rule = rules.getFields().stream().filter(field -> field.getField().equals(candidate.field())).findFirst().orElse(null);
            String comparison = "UNVERIFIABLE";
            boolean ambiguous = rule != null && rule.getExtractionStatus()
                    == AdminDocumentVerificationResponse.ExtractionStatus.AMBIGUOUS;
            if (fieldAllowed && valueInEvidence && !ambiguous && rule != null && StringUtils.hasText(rule.getSubmittedValue())) {
                comparison = normalizeField(candidate.field(), value).equals(normalizeField(candidate.field(), rule.getSubmittedValue()))
                        ? "MATCH" : "MISMATCH";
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

    private boolean validFieldFormat(String field, String value) {
        if ("businessNumber".equals(field)) return value.replaceAll("[\\h-]", "").matches("\\d{10}");
        if (Set.of("openingDate", "issueDate", "expiryDate").contains(field)) {
            String normalized = value.strip().replace('년', '-').replace('월', '-').replace("일", "")
                    .replace('.', '-').replace('/', '-').replaceAll("\\h+", "");
            try {
                if (normalized.matches("\\d{8}")) LocalDate.parse(normalized, DateTimeFormatter.BASIC_ISO_DATE);
                else LocalDate.parse(normalized, DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT));
                return true;
            } catch (DateTimeParseException ignored) {
                return false;
            }
        }
        return true;
    }

    private String normalizeField(String field, String value) {
        if ("businessNumber".equals(field)) return value.replaceAll("[\\h-]", "");
        if (Set.of("openingDate", "issueDate", "expiryDate").contains(field)) {
            String normalized = value.strip().replace('년', '-').replace('월', '-').replace("일", "")
                    .replace('.', '-').replace('/', '-').replaceAll("\\h+", "");
            try {
                return (normalized.matches("\\d{8}")
                        ? LocalDate.parse(normalized, DateTimeFormatter.BASIC_ISO_DATE)
                        : LocalDate.parse(normalized, DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT))).toString();
            } catch (DateTimeParseException ignored) { return normalize(value); }
        }
        return normalize(value);
    }
}
