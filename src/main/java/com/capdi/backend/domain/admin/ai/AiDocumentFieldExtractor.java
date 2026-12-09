package com.capdi.backend.domain.admin.ai;

import java.util.List;

/** Optional adapter for a configured AI provider. Implementations must treat OCR text as untrusted data and enforce a provider request deadline. */
public interface AiDocumentFieldExtractor {
    boolean isAvailable();

    List<Suggestion> extract(String documentType, String ocrText, List<String> fieldsToReview);

    record Suggestion(String field, String value, String evidence) {}

    enum FailureCode { TIMEOUT, AUTHENTICATION, PERMISSION, API_DISABLED, QUOTA, MODEL_UNAVAILABLE, PROVIDER_UNAVAILABLE, INVALID_RESPONSE }

    final class ProviderFailureException extends RuntimeException {
        private final FailureCode failureCode;

        public ProviderFailureException(FailureCode failureCode) {
            super("AI provider request failed: " + failureCode);
            this.failureCode = failureCode;
        }

        public FailureCode getFailureCode() { return failureCode; }
    }

    final class ProviderTimeoutException extends RuntimeException {
        public ProviderTimeoutException() { super("AI provider request timed out"); }
    }
}
