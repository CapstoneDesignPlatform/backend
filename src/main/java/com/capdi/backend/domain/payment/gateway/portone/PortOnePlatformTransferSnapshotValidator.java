package com.capdi.backend.domain.payment.gateway.portone;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-side consistency boundary for a future PortOne Platform order-transfer integration.
 * This class does not build or submit POST /platform/transfers/order requests. PortOne applies
 * the configured contract to order details; CAPDI must not infer that contract's fee/tax rules.
 */
public final class PortOnePlatformTransferSnapshotValidator {
    private PortOnePlatformTransferSnapshotValidator() { }

    public enum Status { MATCH, MISMATCH, BLOCKED }

    public record InternalSnapshot(String paymentId, String partnerId, String contractId,
                                   BigDecimal approvedSettlementAmount, String currency,
                                   String feePolicyVersion, boolean administratorApproved) { }

    /** Normalized identifiers and settlement amount from a PortOne transfer read response. */
    public record ExternalSnapshot(String paymentId, String partnerId, String contractId,
                                   BigDecimal settlementAmount, String currency) { }

    public record Assessment(Status status, List<String> reasonCodes) {
        public Assessment { reasonCodes = List.copyOf(reasonCodes); }
    }

    public static Assessment compare(InternalSnapshot internal, ExternalSnapshot external) {
        if (internal == null || external == null) return new Assessment(Status.BLOCKED, List.of("SNAPSHOT_MISSING"));
        if (!internal.administratorApproved()) return new Assessment(Status.BLOCKED, List.of("APPROVAL_REQUIRED"));
        if (blank(internal.paymentId()) || blank(internal.partnerId()) || blank(internal.contractId())
                || blank(internal.feePolicyVersion()) || internal.approvedSettlementAmount() == null
                || internal.approvedSettlementAmount().signum() <= 0 || blank(internal.currency())) {
            return new Assessment(Status.BLOCKED, List.of("INTERNAL_SNAPSHOT_INCOMPLETE"));
        }
        if (blank(external.paymentId()) || blank(external.partnerId()) || blank(external.contractId())
                || external.settlementAmount() == null || blank(external.currency())) {
            return new Assessment(Status.BLOCKED, List.of("EXTERNAL_SNAPSHOT_INCOMPLETE"));
        }
        List<String> mismatches = new ArrayList<>();
        if (!internal.paymentId().equals(external.paymentId())) mismatches.add("PAYMENT_ID_MISMATCH");
        if (!internal.partnerId().equals(external.partnerId())) mismatches.add("PARTNER_ID_MISMATCH");
        if (!internal.contractId().equals(external.contractId())) mismatches.add("CONTRACT_ID_MISMATCH");
        if (internal.approvedSettlementAmount().compareTo(external.settlementAmount()) != 0) mismatches.add("SETTLEMENT_AMOUNT_MISMATCH");
        if (!internal.currency().equals(external.currency())) mismatches.add("CURRENCY_MISMATCH");
        return new Assessment(mismatches.isEmpty() ? Status.MATCH : Status.MISMATCH, mismatches);
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
