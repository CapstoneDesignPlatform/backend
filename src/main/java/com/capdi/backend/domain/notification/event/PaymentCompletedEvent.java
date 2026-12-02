package com.capdi.backend.domain.notification.event;

import java.math.BigDecimal;

public record PaymentCompletedEvent(String announcementCode, BigDecimal amount) {
}
