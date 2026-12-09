package com.capdi.backend.domain.admin.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Explicitly opt-in live test. The default Gradle test task excludes the gemini-live tag. */
@Tag("gemini-live")
class GeminiDeveloperApiLiveVerificationTest {
    private static final String MODEL = "gemini-3.5-flash-lite";
    private static final String SYNTHETIC_OCR = "사업자등록증 [합성 데이터]\n"
            + "상호: CAPDI 합성 테스트 상사\n"
            + "대표자: 합성대표\n"
            + "사업자등록번호: NOT-A-REAL-BUSINESS-NUMBER";

    @Test
    void sendsAtMostOneSyntheticRequestAndPrintsOnlyValidationOutcomes() {
        requirePresent("CAPDI_GEMINI_API_KEY");
        requireTrue("CAPDI_OCR_AI_ENABLED");
        requireTrue("CAPDI_OCR_AI_GEMINI_DEVELOPER_ENABLED");
        requireTrue("CAPDI_GEMINI_FREE_TIER_CONFIRMED");
        String configuredModel = System.getenv("CAPDI_GEMINI_DEVELOPER_MODEL");
        if (configuredModel == null || configuredModel.isBlank()) configuredModel = MODEL;
        if (!MODEL.equals(configuredModel)) throw new IllegalStateException("Live test requires the approved model.");
        if ("true".equalsIgnoreCase(System.getenv("CAPDI_OCR_AI_EXTERNAL_DOCUMENTS_ALLOWED"))) {
            throw new IllegalStateException("External document processing must remain disabled.");
        }
        if ("true".equalsIgnoreCase(System.getenv("CAPDI_OCR_AI_GEMINI_ENABLED"))) {
            throw new IllegalStateException("Vertex Gemini must remain disabled.");
        }
        if ("true".equalsIgnoreCase(System.getenv("CAPDI_VISION_OCR_ENABLED"))) {
            throw new IllegalStateException("Google Vision must remain disabled.");
        }

        String apiKey = System.getenv("CAPDI_GEMINI_API_KEY");
        AtomicInteger requestCount = new AtomicInteger();
        AtomicReference<Integer> httpStatus = new AtomicReference<>();
        GeminiDeveloperApiDocumentFieldExtractor.Transport oneShotTransport = (uri, body, key, timeout) -> {
            if (requestCount.incrementAndGet() != 1) {
                throw new IllegalStateException("Live test request limit exceeded.");
            }
            var response = GeminiDeveloperApiDocumentFieldExtractor.sendHttp(uri, body, key, timeout);
            httpStatus.set(response.status());
            return response;
        };
        var extractor = new GeminiDeveloperApiDocumentFieldExtractor(new ObjectMapper(), true, true, true,
                MODEL, Duration.ofSeconds(20), 1, oneShotTransport, () -> apiKey);

        if (!extractor.isAvailable()) throw new IllegalStateException("Gemini provider preflight was not satisfied.");
        List<AiDocumentFieldExtractor.Suggestion> suggestions;
        try {
            suggestions = extractor.extract("BUSINESS_REGISTRATION", SYNTHETIC_OCR, List.of("companyName"));
        } catch (RuntimeException failure) {
            printOutcome(httpStatus.get(), requestCount.get(), false, false, false, List.of());
            String safeCode = failure instanceof AiDocumentFieldExtractor.ProviderFailureException providerFailure
                    ? providerFailure.getFailureCode().name()
                    : failure instanceof AiDocumentFieldExtractor.ProviderTimeoutException ? "TIMEOUT" : "REQUEST_FAILED";
            throw new AssertionError("Gemini live verification failed; safe failure code=" + safeCode);
        }

        int status = httpStatus.get() == null ? -1 : httpStatus.get();
        boolean schemaValid = status >= 200 && status < 300 && suggestions != null;
        boolean fieldValid = schemaValid && !suggestions.isEmpty()
                && suggestions.stream().allMatch(candidate -> Set.of("companyName").contains(candidate.field())
                        && candidate.value() != null && !candidate.value().isBlank() && candidate.value().length() <= 200);
        boolean evidenceValid = fieldValid && suggestions.stream().allMatch(candidate ->
                candidate.evidence() != null && !candidate.evidence().isBlank()
                        && candidate.evidence().length() <= 300
                        && SYNTHETIC_OCR.contains(candidate.evidence())
                        && candidate.evidence().contains(candidate.value()));
        printOutcome(httpStatus.get(), requestCount.get(), schemaValid, fieldValid, evidenceValid, suggestions);
        assertEquals(1, requestCount.get(), "Exactly one external request must be made.");
        assertTrue(status >= 200 && status < 300, "Gemini returned a non-success HTTP status.");
        assertTrue(schemaValid, "The response did not satisfy the adapter JSON shape.");
        assertTrue(fieldValid, "The response did not contain a valid allowed field/value.");
        assertTrue(evidenceValid, "Returned evidence did not match the synthetic OCR input.");
    }

    private static void requirePresent(String variable) {
        String value = System.getenv(variable);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required environment setting is unavailable: " + variable);
        }
    }

    private static void requireTrue(String variable) {
        String value = System.getenv(variable);
        if (!"true".equalsIgnoreCase(value)) {
            throw new IllegalStateException("Required activation setting must be true: " + variable);
        }
    }

    private static void printOutcome(Integer status, int requests, boolean schema, boolean field, boolean evidence,
            List<AiDocumentFieldExtractor.Suggestion> suggestions) {
        String allowedFields = suggestions == null ? "NONE" : suggestions.stream()
                .map(AiDocumentFieldExtractor.Suggestion::field).filter("companyName"::equals).distinct()
                .reduce((left, right) -> left + "," + right).orElse("NONE");
        System.out.println("GEMINI_HTTP_STATUS=" + (status == null ? "NO_RESPONSE" : status));
        System.out.println("GEMINI_GENERATE_CONTENT_REQUESTS=" + requests);
        System.out.println("GEMINI_JSON_SCHEMA_VALID=" + schema);
        System.out.println("GEMINI_EXTRACTED_FIELDS=" + allowedFields);
        System.out.println("GEMINI_FIELD_VALUE_VALID=" + field);
        System.out.println("GEMINI_OCR_EVIDENCE_MATCH=" + evidence);
    }
}
