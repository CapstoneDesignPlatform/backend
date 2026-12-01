package com.capdi.backend.domain.payment.service;

import com.capdi.backend.domain.payment.dto.AdminPaymentWebhookDtos;
import com.capdi.backend.domain.payment.entity.PaymentWebhookAdminAction;
import com.capdi.backend.domain.payment.entity.PaymentWebhookEvent;
import com.capdi.backend.domain.payment.gateway.PaymentGateway;
import com.capdi.backend.domain.payment.repository.PaymentWebhookAdminActionRepository;
import com.capdi.backend.domain.payment.repository.PaymentWebhookEventRepository;
import com.capdi.backend.domain.payment.util.PaymentProcessingKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminPaymentWebhookService {
    private final PaymentWebhookAdminPersistenceService persistence;
    private final PaymentWebhookService webhookService;
    private final PaymentWebhookEventRepository events;
    private final PaymentWebhookAdminActionRepository actions;
    private final PaymentGateway gateway;

    public Page<AdminPaymentWebhookDtos.EventItem> list(PaymentWebhookEvent.State state, Boolean deadLetter,
            int page, int size) {
        return persistence.list(state, deadLetter, page, size).map(AdminPaymentWebhookDtos::event);
    }

    public AdminPaymentWebhookDtos.EventItem detail(Long id) {
        return AdminPaymentWebhookDtos.event(persistence.detail(id));
    }

    public Page<AdminPaymentWebhookDtos.ActionItem> history(Long id, int page, int size) {
        return persistence.history(id, page, size).map(AdminPaymentWebhookDtos::action);
    }

    public AdminPaymentWebhookDtos.ActionItem reprocess(Long adminId, Long eventId, String idempotencyKey,
            AdminPaymentWebhookDtos.ReprocessRequest request) {
        if (request == null || request.expectedVersion() == null || request.reasonCode() == null)
            throw new com.capdi.backend.global.exception.CustomException(com.capdi.backend.global.exception.ErrorCode.INVALID_INPUT);
        var identity = PaymentGatewaySafety.require(gateway, PaymentGateway.Capability.LOOKUP);
        var prepared = persistence.prepare(eventId, adminId, request.expectedVersion(),
                PaymentProcessingKeys.requestKey(idempotencyKey), request.reasonCode(), identity);
        if (!prepared.duplicateRequest()) {
            // Existing processor only calls reconcileInternal -> provider GET; the webhook body is never replayed.
            webhookService.process(eventId);
            persistence.complete(prepared.actionId());
        }
        return AdminPaymentWebhookDtos.action(persistence.action(prepared.actionId()));
    }
}
