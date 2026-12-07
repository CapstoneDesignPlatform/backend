package com.capdi.backend.domain.admin.service;

import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse;
import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse.Candidate;
import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse.ComparisonStatus;
import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse.ExtractionStatus;
import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse.FieldResult;
import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse.OverallStatus;
import com.capdi.backend.domain.expert.dto.BusinessRegistrationExtraction;
import com.capdi.backend.domain.expert.entity.BusinessRegistrationInfo;
import com.capdi.backend.domain.expert.entity.ExpertCertificate;
import com.capdi.backend.domain.expert.entity.ExpertFile;
import com.capdi.backend.domain.expert.entity.FileTypeEnum;
import com.capdi.backend.domain.expert.entity.OcrStatusEnum;
import com.capdi.backend.domain.expert.repository.BusinessRegistrationInfoRepository;
import com.capdi.backend.domain.expert.repository.ExpertCertificateRepository;
import com.capdi.backend.domain.expert.repository.ExpertFileRepository;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.domain.expert.service.ExpertFileLockService;
import com.capdi.backend.domain.expert.util.BusinessRegistrationExtractor;
import com.capdi.backend.domain.expert.util.CertificateDocumentExtractor;
import com.capdi.backend.domain.expert.util.CertificateDocumentExtractor.Field;
import com.capdi.backend.domain.expert.util.CertificateDocumentExtractor.Result;
import com.capdi.backend.domain.expert.util.CertificateDocumentExtractor.State;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class AdminDocumentVerificationService {
    private final ExpertProfileRepository profiles;
    private final ExpertFileRepository files;
    private final ExpertFileLockService fileLock;
    private final ExpertCertificateRepository certificates;
    private final BusinessRegistrationInfoRepository businessInfos;
    private final BusinessRegistrationExtractor businessExtractor;
    private final CertificateDocumentExtractor certificateExtractor;

    /** Computes a non-persistent, current-revision snapshot for an ADMIN review request. */
    @Transactional
    public AdminDocumentVerificationResponse analyze(Long userId, Long fileId, Long expectedVersion) {
        if (expectedVersion == null || expectedVersion <= 0) throw new CustomException(ErrorCode.EXPERT_VERIFICATION_STALE);
        var profile = profiles.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.EXPERT_PROFILE_NOT_FOUND));
        if (!profile.isReviewDocumentsCurrent() || profile.getReviewVersion() != expectedVersion) {
            throw new CustomException(ErrorCode.EXPERT_VERIFICATION_STALE);
        }

        ExpertFile file = fileLock.lockCurrent(fileId);
        if (!profile.getId().equals(file.getExpertProfile().getId())) throw new CustomException(ErrorCode.NOT_FOUND);
        files.findSubmittedDocument(profile.getId(), fileId, FileTypeEnum.CERTIFICATE,
                        FileTypeEnum.BUSINESS_REGISTRATION)
                .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));

        if (file.getFileType() == FileTypeEnum.BUSINESS_REGISTRATION) {
            BusinessRegistrationInfo info = businessInfos.findLatestForProfiles(List.of(profile.getId())).stream()
                    .filter(row -> row.getFile().getId().equals(fileId)).findFirst()
                    .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
            return business(userId, file, expectedVersion, info);
        }
        if (file.getFileType() == FileTypeEnum.CERTIFICATE) {
            ExpertCertificate certificate = certificates.findByExpertProfileIdOrderByCreatedAtDescIdDesc(profile.getId()).stream()
                    .filter(row -> row.getFile().getId().equals(fileId)).findFirst()
                    .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
            return certificate(userId, file, expectedVersion, certificate);
        }
        throw new CustomException(ErrorCode.NOT_FOUND);
    }

    private AdminDocumentVerificationResponse business(Long userId, ExpertFile file, long version,
                                                         BusinessRegistrationInfo input) {
        List<FieldResult> results = new ArrayList<>();
        if (file.getOcrStatus() == OcrStatusEnum.SUCCEEDED && StringUtils.hasText(file.getOcrRawText())) {
            BusinessRegistrationExtraction extraction = businessExtractor.extract(file.getOcrRawText());
            addBusiness(results, "businessNumber", "사업자등록번호", extraction.getBusinessNumber(),
                    input.getBusinessNumber(), AdminDocumentVerificationService::normalizeBusinessNumber);
            addBusiness(results, "companyName", "상호명", extraction.getCompanyName(),
                    input.getCompanyName(), AdminDocumentVerificationService::normalizeName);
            addBusiness(results, "representativeName", "대표자명", extraction.getRepresentativeName(),
                    input.getRepresentativeName(), AdminDocumentVerificationService::normalizeName);
            addBusiness(results, "openingDate", "개업일", extraction.getOpeningDate(), input.getOpeningDate(),
                    value -> value == null ? null : value.toString());
        } else {
            results.add(unavailable("businessNumber", "사업자등록번호", input.getBusinessNumber()));
            results.add(unavailable("companyName", "상호명", input.getCompanyName()));
            results.add(unavailable("representativeName", "대표자명", input.getRepresentativeName()));
            results.add(unavailable("openingDate", "개업일", input.getOpeningDate() == null ? null : input.getOpeningDate().toString()));
        }
        return response(userId, file, version, "BUSINESS_REGISTRATION", results);
    }

    private void addBusiness(List<FieldResult> target, String key, String label, BusinessRegistrationExtraction.Field<?> field,
                             Object submitted, Function<String, String> normalize) {
        ExtractionStatus state = field == null ? ExtractionStatus.NOT_FOUND : switch (field.getStatus()) {
            case CANDIDATE -> ExtractionStatus.VALUE_FOUND;
            case MISSING -> ExtractionStatus.NOT_FOUND;
            case INVALID, NEEDS_CONFIRMATION -> ExtractionStatus.AMBIGUOUS;
        };
        List<Candidate> candidates = field == null || field.getCandidates() == null ? List.of()
                : field.getCandidates().stream().map(candidate -> candidate(candidate.getValue() == null ? null : candidate.getValue().toString(), candidate.isValid(),
                        candidate.getReason(), candidate.getLineNumber(), candidate.getLabel(), candidate.getRaw())).toList();
        String extracted = field == null || field.getValue() == null ? null : field.getValue().toString();
        target.add(field(key, label, state, extracted, submitted == null ? null : submitted.toString(),
                compare(state, extracted, submitted == null ? null : submitted.toString(), normalize), candidates));
    }

    private AdminDocumentVerificationResponse certificate(Long userId, ExpertFile file, long version,
                                                            ExpertCertificate input) {
        List<FieldResult> results = new ArrayList<>();
        Map<Field, Result> extracted = file.getOcrStatus() == OcrStatusEnum.SUCCEEDED && StringUtils.hasText(file.getOcrRawText())
                ? certificateExtractor.extract(file.getOcrRawText()) : Map.of();
        addCertificate(results, extracted, Field.CERTIFICATE_NAME, "certificateName", "자격증명", input.getCertificateName(),
                AdminDocumentVerificationService::normalizeName, file);
        addCertificate(results, extracted, Field.ISSUING_AUTHORITY, "issuingAuthority", "발급기관", null,
                AdminDocumentVerificationService::normalizeName, file);
        addCertificate(results, extracted, Field.ISSUE_DATE, "issueDate", "발급일", input.getIssueDate().toString(),
                Function.identity(), file);
        var expiry = input.getExpiryDate() != null ? input.getExpiryDate() : input.getExpiredAt();
        addCertificate(results, extracted, Field.EXPIRY_DATE, "expiryDate", "만료일", expiry == null ? null : expiry.toString(),
                Function.identity(), file);
        addCertificate(results, extracted, Field.CERTIFICATE_NUMBER, "certificateNumber", "자격번호", input.getCertificateNumber(),
                AdminDocumentVerificationService::normalizeName, file);
        return response(userId, file, version, "CERTIFICATE", results);
    }

    private void addCertificate(List<FieldResult> target, Map<Field, Result> extracted, Field source, String key,
                                String label, String submitted, Function<String, String> normalize, ExpertFile file) {
        if (file.getOcrStatus() != OcrStatusEnum.SUCCEEDED || !StringUtils.hasText(file.getOcrRawText())) {
            target.add(unavailable(key, label, submitted));
            return;
        }
        Result result = extracted.get(source);
        ExtractionStatus state = result == null ? ExtractionStatus.NOT_FOUND : switch (result.state()) {
            case VALUE_FOUND -> ExtractionStatus.VALUE_FOUND;
            case NOT_FOUND -> ExtractionStatus.NOT_FOUND;
            case AMBIGUOUS -> ExtractionStatus.AMBIGUOUS;
        };
        List<Candidate> candidates = result == null ? List.of() : result.candidates().stream()
                .map(candidate -> candidate(candidate.value(), candidate.valid(), candidate.reason(), candidate.lineNumber(), label,
                        candidate.raw())).toList();
        String value = result == null ? null : result.value();
        target.add(field(key, label, state, value, submitted, compare(state, value, submitted, normalize), candidates));
    }

    private Candidate candidate(String value, boolean valid, String reason, int line, String label, String raw) {
        String evidence = ((label == null || label.isBlank()) ? "" : label + ": ") + (raw == null ? "" : raw);
        if (evidence.length() > 300) evidence = evidence.substring(0, 300);
        evidence = evidence.replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", " ");
        return Candidate.builder().value(value).valid(valid).reason(reason).lineNumber(line).evidence(evidence).build();
    }

    private FieldResult unavailable(String key, String label, String submitted) {
        return field(key, label, ExtractionStatus.UNAVAILABLE, null, submitted, ComparisonStatus.UNVERIFIABLE, List.of());
    }

    private FieldResult field(String key, String label, ExtractionStatus extraction, String value, String submitted,
                              ComparisonStatus comparison, List<Candidate> candidates) {
        return FieldResult.builder().field(key).label(label).extractionStatus(extraction).extractedValue(value)
                .submittedValue(submitted).comparisonStatus(comparison).candidates(candidates).build();
    }

    private ComparisonStatus compare(ExtractionStatus extraction, String extracted, String submitted,
                                     Function<String, String> normalize) {
        if (extraction == ExtractionStatus.UNAVAILABLE || extraction == ExtractionStatus.AMBIGUOUS) return ComparisonStatus.UNVERIFIABLE;
        if (extraction == ExtractionStatus.NOT_FOUND || !StringUtils.hasText(extracted)) return ComparisonStatus.MISSING;
        if (!StringUtils.hasText(submitted)) return ComparisonStatus.UNVERIFIABLE;
        return normalize.apply(extracted).equals(normalize.apply(submitted)) ? ComparisonStatus.MATCH : ComparisonStatus.MISMATCH;
    }

    private AdminDocumentVerificationResponse response(Long userId, ExpertFile file, long version, String type,
                                                        List<FieldResult> fields) {
        boolean mismatch = fields.stream().anyMatch(field -> field.getComparisonStatus() == ComparisonStatus.MISMATCH);
        boolean complete = !fields.isEmpty() && fields.stream().allMatch(field -> field.getComparisonStatus() == ComparisonStatus.MATCH);
        OverallStatus status = mismatch ? OverallStatus.REVIEW_REQUIRED
                : complete ? OverallStatus.NO_DISCREPANCY_FOUND : OverallStatus.INSUFFICIENT_EVIDENCE;
        return AdminDocumentVerificationResponse.builder().userId(userId).fileId(file.getId()).documentType(type)
                .reviewVersion(version).ocrRevision(file.getOcrRevision()).ocrStatus(file.getOcrStatus())
                .analyzedAt(LocalDateTime.now()).overallStatus(status).requiresHumanReview(true).fields(List.copyOf(fields)).build();
    }

    private static String normalizeBusinessNumber(String value) {
        return value.replaceAll("[\\h-]", "");
    }

    private static String normalizeName(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).replaceAll("\\h+", " ").strip().toLowerCase(Locale.ROOT);
    }
}
