package com.capdi.backend.domain.payment.repository;

import com.capdi.backend.domain.payment.entity.PaymentWebhookAdminAction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentWebhookAdminActionRepository extends JpaRepository<PaymentWebhookAdminAction, Long> {
    Optional<PaymentWebhookAdminAction> findByEventIdAndRequestKeyHash(Long eventId, String requestKeyHash);
    Page<PaymentWebhookAdminAction> findByEventIdOrderByCreatedAtDescIdDesc(Long eventId, Pageable pageable);
}
