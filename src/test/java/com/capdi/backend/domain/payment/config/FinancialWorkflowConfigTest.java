package com.capdi.backend.domain.payment.config;

import com.capdi.backend.domain.payment.gateway.FinancialGateway;
import com.capdi.backend.domain.payment.gateway.portone.PortOneFinancialGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinancialWorkflowConfigTest {
    @TempDir Path tempDir;

    @Test
    void financialProviderRemainsDisabledByDefault() {
        FinancialGateway gateway = new FinancialWorkflowConfig()
                .financialGateway(new MockEnvironment(), new ObjectMapper());

        assertThat(gateway.canSubmit(FinancialGateway.Kind.REFUND)).isFalse();
        assertThat(gateway.canLookup(FinancialGateway.Kind.REFUND)).isFalse();
        assertThat(gateway.identity().environment()).isEqualTo("DISABLED");
    }

    @Test
    void financialAdapterUsesPaymentSecretFileAndPaymentProxySettings() throws Exception {
        Path secret = tempDir.resolve("synthetic-api-secret");
        Files.writeString(secret, "SYNTHETIC_API_SECRET");
        var env = new MockEnvironment()
                .withProperty("financial.portone.enabled", "true")
                .withProperty("financial.portone.sandbox-approved", "true")
                .withProperty("financial.portone.environment", "SANDBOX")
                .withProperty("financial.portone.refund-enabled", "true")
                .withProperty("financial.policy.refund-reviewed", "true")
                .withProperty("payment.portone.store-id", "synthetic_store")
                .withProperty("payment.portone.channel-key", "synthetic_channel")
                .withProperty("payment.portone.api-secret-file", secret.toString())
                .withProperty("payment.portone.timeout-ms", "7000")
                .withProperty("payment.portone.egress-proxy.host", "proxy.synthetic.test")
                .withProperty("payment.portone.egress-proxy.port", "18443");

        FinancialGateway gateway = new FinancialWorkflowConfig().financialGateway(env, new ObjectMapper());

        assertThat(gateway).isInstanceOf(PortOneFinancialGateway.class);
        assertThat(gateway.identity().store()).isEqualTo("synthetic_store");
        assertThat(gateway.identity().environment()).isEqualTo("SANDBOX");
        assertThat(gateway.canLookup(FinancialGateway.Kind.REFUND)).isTrue();
        assertThat(gateway.canSubmit(FinancialGateway.Kind.REFUND)).isTrue();
        assertThat(gateway.canSubmit(FinancialGateway.Kind.PAYOUT)).isFalse();
    }

    @Test
    void enabledFinancialAdapterFailsClosedWhenSharedProxyIsMissing() throws Exception {
        Path secret = tempDir.resolve("synthetic-api-secret");
        Files.writeString(secret, "SYNTHETIC_API_SECRET");
        var env = new MockEnvironment()
                .withProperty("financial.portone.enabled", "true")
                .withProperty("financial.portone.sandbox-approved", "true")
                .withProperty("financial.portone.environment", "SANDBOX")
                .withProperty("payment.portone.store-id", "synthetic_store")
                .withProperty("payment.portone.channel-key", "synthetic_channel")
                .withProperty("payment.portone.api-secret-file", secret.toString());

        assertThatThrownBy(() -> new FinancialWorkflowConfig().financialGateway(env, new ObjectMapper()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("PortOne egress proxy configuration required");
    }
}
