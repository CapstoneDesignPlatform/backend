package com.capdi.backend.domain.payment.service;

import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.gateway.PaymentGateway;
import com.capdi.backend.domain.payment.repository.*;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.time.Clock;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentWebhookAdminPersistenceService {
    private final PaymentWebhookEventRepository events;
    private final PaymentWebhookAdminActionRepository actions;
    private final PaymentAttemptRepository attempts;
    private final PaymentSourceRepository sources;
    private final EntityManager em;
    private final Clock clock;

    public Page<PaymentWebhookEvent> list(PaymentWebhookEvent.State state, Boolean deadLetter, int page, int size) {
        validatePage(page, size);
        Specification<PaymentWebhookEvent> spec = (root, query, cb) -> cb.and(
                state == null ? cb.conjunction() : cb.equal(root.get("state"), state),
                deadLetter == null ? cb.conjunction() : cb.equal(root.get("deadLetter"), deadLetter));
        return events.findAll(spec, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id").descending())));
    }

    public PaymentWebhookEvent detail(Long id) { return events.findById(id).orElseThrow(() -> notFound()); }

    public Page<PaymentWebhookAdminAction> history(Long id, int page, int size) {
        validatePage(page, size);
        if (!events.existsById(id)) throw notFound();
        return actions.findByEventIdOrderByCreatedAtDescIdDesc(id, PageRequest.of(page, size));
    }

    public PaymentWebhookAdminAction action(Long id) { return actions.findById(id).orElseThrow(() -> notFound()); }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Prepared prepare(Long eventId, Long adminId, Long expectedVersion, String keyHash,
            PaymentWebhookAdminAction.ReasonCode reason, PaymentGateway.Identity currentIdentity) {
        if (!"ADMIN".equals(sources.userType(adminId, true).orElse(""))) throw new CustomException(ErrorCode.FORBIDDEN);
        var event = events.lockById(eventId).orElseThrow(() -> notFound());
        em.refresh(event, LockModeType.PESSIMISTIC_WRITE);
        var existing = actions.findByEventIdAndRequestKeyHash(eventId, keyHash);
        if (existing.isPresent()) return new Prepared(existing.get().getId(), true);
        if (expectedVersion == null || reason == null || event.getVersion() != expectedVersion
                || !event.isDeadLetter() || event.getState() == PaymentWebhookEvent.State.PROCESSING) throw conflict();
        if (!event.getProviderCode().equals(currentIdentity.code())
                || !event.getProviderAccountId().equals(currentIdentity.providerAccountId())
                || event.getEnvironment() != currentIdentity.environment()) throw conflict();
        var attempt = attempts.findById(event.getAttemptId()).orElseThrow(() -> notFound());
        var ref = attempt.reference();
        if (!ref.identity().equals(currentIdentity) || !attempt.getPayment().ownsAttempt(attempt.getId())) throw conflict();
        int before = event.getAttemptCount();
        try { event.authorizeManualReplay(clock.instant()); }
        catch (IllegalStateException ex) { throw conflict(); }
        var action = actions.saveAndFlush(PaymentWebhookAdminAction.requested(eventId, adminId, keyHash, reason, before));
        return new Prepared(action.getId(), false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentWebhookAdminAction complete(Long actionId) {
        var action = actions.findById(actionId).orElseThrow(() -> notFound());
        var event = events.findById(action.getEventId()).orElseThrow(() -> notFound());
        action.complete(event, clock.instant());
        return action;
    }

    public record Prepared(Long actionId, boolean duplicateRequest) {}

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new CustomException(ErrorCode.INVALID_INPUT);
    }
    private static CustomException notFound() { return new CustomException(ErrorCode.NOT_FOUND); }
    private static CustomException conflict() { return new CustomException(ErrorCode.PAYMENT_EVENT_CONFLICT); }
}
