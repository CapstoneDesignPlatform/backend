package com.capdi.backend.domain.payment.dto;

import com.capdi.backend.domain.payment.entity.InternalTaxDocument;
import com.capdi.backend.domain.payment.entity.PaymentTaxInvoiceDraft;
import com.capdi.backend.domain.payment.gateway.FinancialGateway;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Admin-only projection. Party details originate from encrypted immutable snapshots. */
public record AdminTaxDocumentListItem(
        @JsonProperty("tax_document_id") Long taxDocumentId,
        @JsonProperty("payment_id") Long paymentId,
        PaymentTaxInvoiceDraft.Kind kind,
        InternalTaxDocument.State state,
        Party supplier,
        Party recipient,
        BigDecimal supply,
        BigDecimal vat,
        BigDecimal total,
        @JsonProperty("write_date") LocalDate writeDate,
        @JsonProperty("legally_issued") boolean legallyIssued,
        @JsonProperty("nts_state") FinancialGateway.NtsState ntsState,
        @JsonProperty("canonical_operation_state") String canonicalOperationState,
        @JsonProperty("issuance_executable") boolean issuanceExecutable) {

    public record Party(
            String role,
            @JsonProperty("business_registration_number") String businessRegistrationNumber,
            String name,
            @JsonProperty("representative_name") String representativeName,
            String email) { }
}
