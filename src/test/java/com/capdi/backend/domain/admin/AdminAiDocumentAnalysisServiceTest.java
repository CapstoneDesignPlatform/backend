package com.capdi.backend.domain.admin;

import com.capdi.backend.domain.admin.ai.AiDocumentFieldExtractor;
import com.capdi.backend.domain.admin.dto.AdminAiDocumentAnalysisResponse;
import com.capdi.backend.domain.admin.dto.AdminDocumentVerificationResponse;
import com.capdi.backend.domain.admin.service.AdminAiDocumentAnalysisService;
import com.capdi.backend.domain.admin.service.AdminDocumentVerificationService;
import com.capdi.backend.domain.expert.entity.ExpertFile;
import com.capdi.backend.domain.expert.entity.OcrStatusEnum;
import com.capdi.backend.domain.expert.repository.ExpertFileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminAiDocumentAnalysisServiceTest {
    @Mock AdminDocumentVerificationService ruleAnalysis;
    @Mock ExpertFileRepository files;
    @Mock ObjectProvider<AiDocumentFieldExtractor> extractors;
    @Mock ExpertFile file;
    private AdminAiDocumentAnalysisService service;
    private AdminDocumentVerificationResponse rules;

    @BeforeEach
    void setUp() {
        service = new AdminAiDocumentAnalysisService(ruleAnalysis, files, extractors);
        var field = AdminDocumentVerificationResponse.FieldResult.builder().field("companyName")
                .label("상호").extractionStatus(AdminDocumentVerificationResponse.ExtractionStatus.NOT_FOUND)
                .submittedValue("샘플상사").comparisonStatus(AdminDocumentVerificationResponse.ComparisonStatus.MISSING)
                .candidates(List.of()).build();
        rules = AdminDocumentVerificationResponse.builder().userId(10L).fileId(20L)
                .documentType("BUSINESS_REGISTRATION").reviewVersion(3).ocrRevision(4)
                .ocrStatus(OcrStatusEnum.SUCCEEDED).analyzedAt(java.time.LocalDateTime.now())
                .overallStatus(AdminDocumentVerificationResponse.OverallStatus.INSUFFICIENT_EVIDENCE)
                .requiresHumanReview(true).fields(List.of(field)).build();
        when(ruleAnalysis.analyze(10L, 20L, 3L)).thenReturn(rules);
        when(files.findById(20L)).thenReturn(Optional.of(file));
        when(file.getOcrStatus()).thenReturn(OcrStatusEnum.SUCCEEDED);
        lenient().when(file.getOcrRawText()).thenReturn("사업자등록증\n상호 샘플상사");
    }

    @Test
    void providerNotConfiguredLeavesRuleAnalysisAvailable() {
        var result = service.analyze(10L, 20L, 3L);
        assertEquals(AdminAiDocumentAnalysisResponse.Status.NOT_CONFIGURED, result.getStatus());
        assertEquals(4, result.getOcrRevision());
        assertTrue(result.getFields().isEmpty());
    }

    @Test
    void oversizedOcrInputDoesNotReachProvider() {
        when(file.getOcrRawText()).thenReturn("x".repeat(100_001));
        var result = service.analyze(10L, 20L, 3L);
        assertEquals(AdminAiDocumentAnalysisResponse.Status.INPUT_TOO_LARGE, result.getStatus());
        verifyNoInteractions(extractors);
    }

    @Test
    void acceptsOnlySuggestionWithExactOcrEvidence() {
        ReflectionTestUtils.setField(service, "aiEnabled", true);
        var extractor = extractor(List.of(
                new AiDocumentFieldExtractor.Suggestion("companyName", "샘플상사", "상호 샘플상사")));
        when(extractors.orderedStream()).thenReturn(Stream.of(extractor));
        var result = service.analyze(10L, 20L, 3L);
        assertEquals(AdminAiDocumentAnalysisResponse.Status.COMPLETED, result.getStatus());
        assertEquals(AdminAiDocumentAnalysisResponse.EvidenceStatus.VERIFIED, result.getFields().getFirst().getEvidenceStatus());
        assertEquals("MATCH", result.getFields().getFirst().getComparisonStatus());
    }

    @Test
    void rejectsHallucinatedValueAndEvidence() {
        ReflectionTestUtils.setField(service, "aiEnabled", true);
        var extractor = extractor(List.of(
                new AiDocumentFieldExtractor.Suggestion("companyName", "생성된가짜상호", "OCR에 없는 문구")));
        when(extractors.orderedStream()).thenReturn(Stream.of(extractor));
        var response = service.analyze(10L, 20L, 3L);
        assertEquals(AdminAiDocumentAnalysisResponse.Status.COMPLETED, response.getStatus());
        var field = response.getFields().getFirst();
        assertEquals(AdminAiDocumentAnalysisResponse.EvidenceStatus.REJECTED, field.getEvidenceStatus());
        assertNull(field.getValue());
        assertNull(field.getEvidence());
    }

    @Test
    void providerFailureIsReportedWithoutReplacingRules() {
        ReflectionTestUtils.setField(service, "aiEnabled", true);
        var extractor = mock(AiDocumentFieldExtractor.class);
        when(extractor.isAvailable()).thenReturn(true);
        when(extractor.extract(anyString(), anyString(), anyList())).thenThrow(new IllegalStateException("private payload"));
        when(extractors.orderedStream()).thenReturn(Stream.of(extractor));
        var result = service.analyze(10L, 20L, 3L);
        assertEquals(AdminAiDocumentAnalysisResponse.Status.FAILED, result.getStatus());
        assertTrue(result.getFields().isEmpty());
    }

    @Test
    void providerTimeoutIsReportedWithoutExposingProviderException() {
        ReflectionTestUtils.setField(service, "aiEnabled", true);
        var extractor = mock(AiDocumentFieldExtractor.class);
        when(extractor.isAvailable()).thenReturn(true);
        when(extractor.extract(anyString(), anyString(), anyList()))
                .thenThrow(new AiDocumentFieldExtractor.ProviderTimeoutException());
        when(extractors.orderedStream()).thenReturn(Stream.of(extractor));
        assertEquals(AdminAiDocumentAnalysisResponse.Status.FAILED, service.analyze(10L, 20L, 3L).getStatus());
    }

    @Test
    void ambiguousRuleFieldCannotBeResolvedByOneAiCandidate() {
        ReflectionTestUtils.setField(service, "aiEnabled", true);
        var ambiguousField = AdminDocumentVerificationResponse.FieldResult.builder().field("companyName")
                .label("상호").extractionStatus(AdminDocumentVerificationResponse.ExtractionStatus.AMBIGUOUS)
                .submittedValue("샘플상사").comparisonStatus(AdminDocumentVerificationResponse.ComparisonStatus.UNVERIFIABLE)
                .candidates(List.of()).build();
        rules = AdminDocumentVerificationResponse.builder().userId(10L).fileId(20L)
                .documentType("BUSINESS_REGISTRATION").reviewVersion(3).ocrRevision(4)
                .ocrStatus(OcrStatusEnum.SUCCEEDED).analyzedAt(java.time.LocalDateTime.now())
                .overallStatus(AdminDocumentVerificationResponse.OverallStatus.INSUFFICIENT_EVIDENCE)
                .requiresHumanReview(true).fields(List.of(ambiguousField)).build();
        when(ruleAnalysis.analyze(10L, 20L, 3L)).thenReturn(rules);
        var extractor = extractor(List.of(
                new AiDocumentFieldExtractor.Suggestion("companyName", "샘플상사", "상호 샘플상사")));
        when(extractors.orderedStream()).thenReturn(Stream.of(extractor));
        var response = service.analyze(10L, 20L, 3L);
        assertEquals(AdminAiDocumentAnalysisResponse.Status.COMPLETED, response.getStatus());
        var field = response.getFields().getFirst();
        assertEquals(AdminAiDocumentAnalysisResponse.EvidenceStatus.UNVERIFIABLE, field.getEvidenceStatus());
        assertEquals("UNVERIFIABLE", field.getComparisonStatus());
    }

    private AiDocumentFieldExtractor extractor(List<AiDocumentFieldExtractor.Suggestion> suggestions) {
        return new AiDocumentFieldExtractor() {
            @Override public boolean isAvailable() { return true; }
            @Override public List<Suggestion> extract(String type, String text, List<String> fields) { return suggestions; }
        };
    }
}
