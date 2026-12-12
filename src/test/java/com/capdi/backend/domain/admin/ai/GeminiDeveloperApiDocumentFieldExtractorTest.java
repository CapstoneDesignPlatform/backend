package com.capdi.backend.domain.admin.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class GeminiDeveloperApiDocumentFieldExtractorTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void sendsDeveloperGenerateContentRequestWithSchemaAndApiKeyHeaderValueOutsideUrl() throws Exception {
        AtomicReference<URI> uri = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> usedKey = new AtomicReference<>();
        var extractor = extractor(true, true, "gemini-3.5-flash-lite", (endpoint, request, key, timeout) -> {
            uri.set(endpoint); body.set(new String(request, StandardCharsets.UTF_8)); usedKey.set(key);
            return ok("{\"candidates\":[{\"field\":\"companyName\",\"value\":\"Sample Co\",\"evidence\":\"Name: Sample Co\"}]}");
        });
        var result = extractor.extract("BUSINESS_REGISTRATION", "Name: Sample Co", List.of("companyName"));

        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent", uri.get().toString());
        assertEquals("test-only-key", usedKey.get());
        assertFalse(uri.get().toString().contains("test-only-key"));
        var config = mapper.readTree(body.get()).path("generationConfig");
        assertEquals("application/json", config.path("responseMimeType").asText());
        assertTrue(config.has("responseJsonSchema"));
        assertEquals("companyName", result.getFirst().field());
    }

    @Test
    void requiresExplicitFreeTierConfirmationAndAllowlistedModel() {
        var noConfirmation = new GeminiDeveloperApiDocumentFieldExtractor(mapper, true, true, false,
                "gemini-3.5-flash-lite", Duration.ofSeconds(8), 20, (u,b,k,t) -> { fail("must not send"); return null; }, () -> "test-only-key");
        var wrongModel = extractor(true, true, "gemini-3.8-flash", (u,b,k,t) -> { fail("must not send"); return null; });
        var priorRestrictedModel = extractor(true, true, "gemini-2.5-flash-lite", (u,b,k,t) -> { fail("must not send"); return null; });
        assertFalse(noConfirmation.isAvailable());
        assertFalse(wrongModel.isAvailable());
        assertFalse(priorRestrictedModel.isAvailable());
    }

    @Test
    void inactiveFlagsOrMissingKeyNeverCallTransport() {
        var parentOff = new GeminiDeveloperApiDocumentFieldExtractor(mapper, false, true, true,
                "gemini-3.5-flash-lite", Duration.ofSeconds(8), 20, (u,b,k,t) -> { fail("must not send"); return null; }, () -> "key");
        var providerOff = new GeminiDeveloperApiDocumentFieldExtractor(mapper, true, false, true,
                "gemini-3.5-flash-lite", Duration.ofSeconds(8), 20, (u,b,k,t) -> { fail("must not send"); return null; }, () -> "key");
        var missingKey = new GeminiDeveloperApiDocumentFieldExtractor(mapper, true, true, true,
                "gemini-3.5-flash-lite", Duration.ofSeconds(8), 20, (u,b,k,t) -> { fail("must not send"); return null; }, () -> " ");
        assertFalse(parentOff.isAvailable());
        assertFalse(providerOff.isAvailable());
        assertFalse(missingKey.isAvailable());
    }

    @Test
    void mapsAuthPermissionQuotaAndTimeoutWithoutProviderBodyLeak() {
        assertFailure(401, AiDocumentFieldExtractor.FailureCode.AUTHENTICATION);
        assertFailure(403, AiDocumentFieldExtractor.FailureCode.PERMISSION);
        assertFailure(429, AiDocumentFieldExtractor.FailureCode.QUOTA);
        assertFailure(503, AiDocumentFieldExtractor.FailureCode.PROVIDER_UNAVAILABLE);
        var timeout = extractor(true, true, "gemini-3.5-flash-lite", (u,b,k,t) -> { throw new AiDocumentFieldExtractor.ProviderTimeoutException(); });
        assertThrows(AiDocumentFieldExtractor.ProviderTimeoutException.class,
                () -> timeout.extract("CERTIFICATE", "Issuer: Synthetic", List.of("issuingAuthority")));
    }

    @Test
    void rejectsMalformedSchemaUnexpectedOrUngroundedShapeAtAdapterBoundary() {
        var malformed = extractor(true, true, "gemini-3.5-flash-lite", (u,b,k,t) -> ok("not-json"));
        assertEquals(AiDocumentFieldExtractor.FailureCode.INVALID_RESPONSE,
                assertThrows(AiDocumentFieldExtractor.ProviderFailureException.class,
                        () -> malformed.extract("CERTIFICATE", "Issuer: Synthetic", List.of("issuingAuthority"))).getFailureCode());
        var extra = extractor(true, true, "gemini-3.5-flash-lite", (u,b,k,t) -> ok(
                "{\"candidates\":[{\"field\":\"companyName\",\"value\":\"fake\",\"evidence\":\"none\",\"confidence\":0.99}]}"));
        assertEquals(AiDocumentFieldExtractor.FailureCode.INVALID_RESPONSE,
                assertThrows(AiDocumentFieldExtractor.ProviderFailureException.class,
                        () -> extra.extract("BUSINESS_REGISTRATION", "Name: real", List.of("companyName"))).getFailureCode());
    }

    @Test
    void rejectsOversizedInputBeforeTransportAndDoesNotRetry429() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var extractor = extractor(true, true, "gemini-3.5-flash-lite", (u,b,k,t) -> {
            calls.incrementAndGet(); return new GeminiDeveloperApiDocumentFieldExtractor.HttpResult(429, new byte[0]);
        });
        assertEquals(AiDocumentFieldExtractor.FailureCode.INVALID_RESPONSE,
                assertThrows(AiDocumentFieldExtractor.ProviderFailureException.class,
                        () -> extractor.extract("CERTIFICATE", "x".repeat(6001), List.of("certificateName"))).getFailureCode());
        assertEquals(0, calls.get());
        assertEquals(AiDocumentFieldExtractor.FailureCode.QUOTA,
                assertThrows(AiDocumentFieldExtractor.ProviderFailureException.class,
                        () -> extractor.extract("CERTIFICATE", "Name: Example", List.of("certificateName"))).getFailureCode());
        assertEquals(1, calls.get());
    }

    @Test
    void enforcesLocalDailyAttemptCap() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var limited = new GeminiDeveloperApiDocumentFieldExtractor(mapper, true, true, true,
                "gemini-3.5-flash-lite", Duration.ofSeconds(8), 1, (u,b,k,t) -> {
                    calls.incrementAndGet(); return ok("{\"candidates\":[]}");
                }, () -> "test-only-key");
        limited.extract("CERTIFICATE", "Name: Example", List.of("certificateName"));
        var failure = assertThrows(AiDocumentFieldExtractor.ProviderFailureException.class,
                () -> limited.extract("CERTIFICATE", "Name: Example", List.of("certificateName")));
        assertEquals(AiDocumentFieldExtractor.FailureCode.QUOTA, failure.getFailureCode());
        assertEquals(1, calls.get());
    }

    private void assertFailure(int status, AiDocumentFieldExtractor.FailureCode expected) {
        var extractor = extractor(true, true, "gemini-3.5-flash-lite", (u,b,k,t) ->
                new GeminiDeveloperApiDocumentFieldExtractor.HttpResult(status, "private provider response".getBytes(StandardCharsets.UTF_8)));
        var error = assertThrows(AiDocumentFieldExtractor.ProviderFailureException.class,
                () -> extractor.extract("CERTIFICATE", "Issuer: Synthetic", List.of("issuingAuthority")));
        assertEquals(expected, error.getFailureCode());
        assertFalse(error.getMessage().contains("private provider response"));
    }

    private GeminiDeveloperApiDocumentFieldExtractor extractor(boolean enabled, boolean confirmed, String model,
            GeminiDeveloperApiDocumentFieldExtractor.Transport transport) {
        return new GeminiDeveloperApiDocumentFieldExtractor(mapper, true, enabled, confirmed, model,
                Duration.ofSeconds(8), 20, transport, () -> "test-only-key");
    }

    private GeminiDeveloperApiDocumentFieldExtractor.HttpResult ok(String text) {
        try {
            String json = mapper.writeValueAsString(java.util.Map.of("candidates", List.of(java.util.Map.of("content",
                    java.util.Map.of("parts", List.of(java.util.Map.of("text", text)))))));
            return new GeminiDeveloperApiDocumentFieldExtractor.HttpResult(200, json.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) { throw new AssertionError(e); }
    }
}
