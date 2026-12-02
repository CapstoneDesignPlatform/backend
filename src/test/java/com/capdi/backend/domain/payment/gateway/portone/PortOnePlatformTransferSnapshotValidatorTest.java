package com.capdi.backend.domain.payment.gateway.portone;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.assertThat;

class PortOnePlatformTransferSnapshotValidatorTest {
    private PortOnePlatformTransferSnapshotValidator.InternalSnapshot internal(boolean approved) {
        return new PortOnePlatformTransferSnapshotValidator.InternalSnapshot(
                "capdi-payment-17", "partner-synthetic-4", "contract-synthetic-2",
                new BigDecimal("900.00"), "KRW", "SETTLEMENT_POLICY_V1", approved);
    }
    private PortOnePlatformTransferSnapshotValidator.ExternalSnapshot external() {
        return new PortOnePlatformTransferSnapshotValidator.ExternalSnapshot(
                "capdi-payment-17", "partner-synthetic-4", "contract-synthetic-2",
                new BigDecimal("900"), "KRW");
    }

    @Test void matchingExternalReadSnapshotIsAcceptedWithoutCreatingTransfer() {
        var assessment = PortOnePlatformTransferSnapshotValidator.compare(internal(true), external());
        assertThat(assessment.status()).isEqualTo(PortOnePlatformTransferSnapshotValidator.Status.MATCH);
        assertThat(assessment.reasonCodes()).isEmpty();
    }

    @Test void identityAmountAndCurrencyDriftAreReportedSeparately() {
        var observed = new PortOnePlatformTransferSnapshotValidator.ExternalSnapshot(
                "other-payment", "other-partner", "other-contract", new BigDecimal("899"), "USD");
        var assessment = PortOnePlatformTransferSnapshotValidator.compare(internal(true), observed);
        assertThat(assessment.status()).isEqualTo(PortOnePlatformTransferSnapshotValidator.Status.MISMATCH);
        assertThat(assessment.reasonCodes()).containsExactlyInAnyOrder("PAYMENT_ID_MISMATCH", "PARTNER_ID_MISMATCH",
                "CONTRACT_ID_MISMATCH", "SETTLEMENT_AMOUNT_MISMATCH", "CURRENCY_MISMATCH");
    }

    @Test void missingApprovalOrContractPolicyFailsClosed() {
        assertThat(PortOnePlatformTransferSnapshotValidator.compare(internal(false), external()).reasonCodes())
                .containsExactly("APPROVAL_REQUIRED");
        var noPolicy = new PortOnePlatformTransferSnapshotValidator.InternalSnapshot(
                "p", "partner", "contract", new BigDecimal("900"), "KRW", "", true);
        assertThat(PortOnePlatformTransferSnapshotValidator.compare(noPolicy, external()).status())
                .isEqualTo(PortOnePlatformTransferSnapshotValidator.Status.BLOCKED);
    }
}
