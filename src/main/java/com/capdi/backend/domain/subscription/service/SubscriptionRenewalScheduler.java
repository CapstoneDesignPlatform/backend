package com.capdi.backend.domain.subscription.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Disabled unless explicitly enabled after provider, consent and operational policy are approved. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "subscription.renewal", name = "scheduler-enabled", havingValue = "true")
public class SubscriptionRenewalScheduler {
    private final SubscriptionService subscriptions;
    @Value("${subscription.renewal.batch-size:25}") private int batchSize;

    @Scheduled(fixedDelayString = "${subscription.renewal.delay-ms:60000}")
    public void runBatch() {
        if (batchSize < 1 || batchSize > 100) return;
        subscriptions.processDueRenewals(batchSize);
    }
}
