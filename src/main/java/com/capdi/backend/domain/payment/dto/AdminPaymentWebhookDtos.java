package com.capdi.backend.domain.payment.dto;

import com.capdi.backend.domain.payment.entity.PaymentEnvironment;
import com.capdi.backend.domain.payment.entity.PaymentWebhookAdminAction;
import com.capdi.backend.domain.payment.entity.PaymentWebhookEvent;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.time.LocalDateTime;
import java.time.Instant;

public final class AdminPaymentWebhookDtos {
    private AdminPaymentWebhookDtos() {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record EventItem(Long eventId, Long attemptId, String providerCode, PaymentEnvironment environment,
            PaymentWebhookEvent.State state, boolean deadLetter, int attemptCount, int manualReplayCount,
            Instant nextAttemptAt, String failureCode, LocalDateTime receivedAt, Long version) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ReprocessRequest(Long expectedVersion, PaymentWebhookAdminAction.ReasonCode reasonCode) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ActionItem(Long actionId, Long eventId, Long adminUserId,
            PaymentWebhookAdminAction.ReasonCode reasonCode, int attemptCountBefore, Integer attemptCountAfter,
            PaymentWebhookAdminAction.ResultCode resultCode, PaymentWebhookEvent.State eventState,
            Boolean deadLetter, String failureCode, LocalDateTime requestedAt, Instant completedAt) {}

    public static EventItem event(PaymentWebhookEvent e) {
        return new EventItem(e.getId(), e.getAttemptId(), e.getProviderCode(), e.getEnvironment(), e.getState(),
                e.isDeadLetter(), e.getAttemptCount(), e.getManualReplayAllowance(), e.getNextAttemptAt(),
                e.getLastFailure(), e.getCreatedAt(), e.getVersion());
    }

    public static ActionItem action(PaymentWebhookAdminAction a) {
        return new ActionItem(a.getId(), a.getEventId(), a.getAdminUserId(), a.getReasonCode(),
                a.getAttemptCountBefore(), a.getAttemptCountAfter(), a.getResultCode(), a.getResultEventState(),
                a.getResultDeadLetter(), a.getResultFailureCode(), a.getCreatedAt(), a.getCompletedAt());
    }
}
