package com.capdi.backend.domain.payment.entity;

import com.capdi.backend.global.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "payment_webhook_admin_actions", uniqueConstraints = {
        @UniqueConstraint(name = "uk_webhook_admin_action_event_key", columnNames = {"event_id", "request_key_hash"})
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentWebhookAdminAction extends BaseTimeEntity {
    public enum ReasonCode { TEMPORARY_PROVIDER_RECOVERED, NETWORK_RECOVERED, STORAGE_RECOVERED }
    public enum ResultCode { REQUESTED, PROCESSED, RETRY_SCHEDULED, DEAD_LETTERED, NO_CHANGE }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "event_id", nullable = false, updatable = false)
    private Long eventId;
    @Column(name = "admin_user_id", nullable = false, updatable = false)
    private Long adminUserId;
    @Column(name = "request_key_hash", nullable = false, length = 64, updatable = false)
    private String requestKeyHash;
    @Enumerated(EnumType.STRING) @Column(name = "reason_code", nullable = false, length = 50, updatable = false)
    private ReasonCode reasonCode;
    @Column(name = "attempt_count_before", nullable = false, updatable = false)
    private int attemptCountBefore;
    @Column(name = "attempt_count_after")
    private Integer attemptCountAfter;
    @Enumerated(EnumType.STRING) @Column(name = "result_code", nullable = false, length = 30)
    private ResultCode resultCode;
    @Enumerated(EnumType.STRING) @Column(name = "result_event_state", length = 20)
    private PaymentWebhookEvent.State resultEventState;
    @Column(name = "result_dead_letter")
    private Boolean resultDeadLetter;
    @Column(name = "result_failure_code", length = 40)
    private String resultFailureCode;
    @Column(name = "completed_at")
    private Instant completedAt;

    public static PaymentWebhookAdminAction requested(Long eventId, Long admin, String keyHash,
            ReasonCode reason, int attemptCount) {
        var action = new PaymentWebhookAdminAction();
        action.eventId = eventId;
        action.adminUserId = admin;
        action.requestKeyHash = keyHash;
        action.reasonCode = reason;
        action.attemptCountBefore = attemptCount;
        action.resultCode = ResultCode.REQUESTED;
        return action;
    }

    public void complete(PaymentWebhookEvent event, Instant now) {
        this.attemptCountAfter = event.getAttemptCount();
        this.resultEventState = event.getState();
        this.resultDeadLetter = event.isDeadLetter();
        this.resultFailureCode = event.getLastFailure();
        this.completedAt = now;
        if (event.getState() == PaymentWebhookEvent.State.PROCESSED) this.resultCode = ResultCode.PROCESSED;
        else if (event.isDeadLetter()) this.resultCode = ResultCode.DEAD_LETTERED;
        else if (event.getAttemptCount() > attemptCountBefore) this.resultCode = ResultCode.RETRY_SCHEDULED;
        else this.resultCode = ResultCode.NO_CHANGE;
    }
}
