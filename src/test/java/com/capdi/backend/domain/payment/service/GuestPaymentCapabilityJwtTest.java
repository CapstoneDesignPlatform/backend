package com.capdi.backend.domain.payment.service;

import com.capdi.backend.global.jwt.JwtUtil;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GuestPaymentCapabilityJwtTest {
    private final JwtUtil jwt = new JwtUtil("synthetic-local-test-signing-secret-value-0123456789", 1_800_000L);

    @Test
    void capabilityIsBoundToOneAnnouncementAndOneScope() {
        String read = jwt.generateGuestPaymentCapability("SYN-ANN-1", "PAYMENT_STATUS_READ");
        String order = jwt.generateGuestPaymentCapability("SYN-ANN-1", "PAYMENT_ORDER_CREATE");
        String attempt = jwt.generateGuestPaymentCapability("SYN-ANN-2", "PAYMENT_ATTEMPT_EXECUTE");

        assertThat(jwt.getGuestPaymentAnnouncementCode(read, "PAYMENT_STATUS_READ")).isEqualTo("SYN-ANN-1");
        assertThat(jwt.getGuestPaymentAnnouncementCode(order, "PAYMENT_ORDER_CREATE")).isEqualTo("SYN-ANN-1");
        assertThat(jwt.getGuestPaymentAnnouncementCode(attempt, "PAYMENT_ATTEMPT_EXECUTE")).isEqualTo("SYN-ANN-2");
        assertThatThrownBy(() -> jwt.getGuestPaymentAnnouncementCode(read, "PAYMENT_ORDER_CREATE")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jwt.getGuestPaymentAnnouncementCode(jwt.generatePhoneToken("01000000000"),
                "PAYMENT_STATUS_READ")).isInstanceOf(RuntimeException.class);
    }

    @Test
    void unsupportedCapabilityCannotBeMinted() {
        assertThatThrownBy(() -> jwt.generateGuestPaymentCapability("SYN-ANN-1", "ADMIN"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
