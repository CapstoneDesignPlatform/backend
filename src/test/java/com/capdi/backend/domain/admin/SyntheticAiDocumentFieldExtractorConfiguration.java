package com.capdi.backend.domain.admin;

import com.capdi.backend.domain.admin.ai.AiDocumentFieldExtractor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Test-only deterministic provider. Never component-scanned by production source. */
@TestConfiguration(proxyBeanMethods = false)
class SyntheticAiDocumentFieldExtractorConfiguration {
    static final AtomicInteger AVAILABILITY_CHECKS = new AtomicInteger();
    static final AtomicInteger RESULT_SCENARIO = new AtomicInteger();

    @Bean
    AiDocumentFieldExtractor syntheticAiDocumentFieldExtractor() {
        return new AiDocumentFieldExtractor() {
            @Override
            public boolean isAvailable() {
                // First eligible call after reset models an unconfigured provider; later calls use this test fixture.
                return AVAILABILITY_CHECKS.getAndIncrement() > 0;
            }

            @Override
            public List<Suggestion> extract(String documentType, String ocrText, List<String> fieldsToReview) {
                int scenario = RESULT_SCENARIO.getAndIncrement();
                if (scenario == 2) throw new ProviderTimeoutException();
                if (scenario == 1) {
                    return List.of(new Suggestion("openingDate", "2099-01-01", "2099-01-01"));
                }
                if (scenario == 0) {
                    return List.of(new Suggestion("openingDate", "2024-02-29", "2024-02-29"));
                }
                return List.of();
            }
        };
    }
}
