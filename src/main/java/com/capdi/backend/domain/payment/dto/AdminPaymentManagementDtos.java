package com.capdi.backend.domain.payment.dto;

import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.gateway.FinancialGateway;
import org.springframework.data.domain.Page;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

public final class AdminPaymentManagementDtos {
    private AdminPaymentManagementDtos() {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Party(Long userId, String name, Long expertProfileId, String businessName) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Settlement(BigDecimal gross, BigDecimal refunded, BigDecimal reserved, BigDecimal paid,
                             BigDecimal recoverable, BigDecimal available, Boolean held, Long version,
                             String policyVersion, PaymentSettlementDraft.State draftState,
                             FinancialOperation.State latestPayoutOperationState,
                             BigDecimal platformAmountSnapshot, BigDecimal expertAmountSnapshot) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RefundSummary(long count, BigDecimal amount, List<StateAmount> byState) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record StateAmount(PaymentRefundRequest.State state, long count, BigDecimal amount) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PaymentItem(Long paymentId, String orderId, String announcementCode, Party client, Party expert,
                              BigDecimal amount, String currency, PaymentMethod method, PaymentStatus paymentStatus,
                              Instant paidAt, LocalDateTime createdAt, String feePolicyVersion,
                              BigDecimal platformFeeAmount, BigDecimal expertSettlementAmount,
                              PaymentAttemptStatus latestAttemptStatus, Settlement settlement,
                              RefundSummary refunds) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PaymentDetail(PaymentItem payment, List<AttemptItem> attempts) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AttemptItem(Long attemptId, int attemptNumber, PaymentAttemptStatus status, PaymentMethod method,
                              String currency, BigDecimal chargeAmount, PaymentEnvironment environment,
                              PaymentProcessingFailure failure, LocalDateTime createdAt) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Approval(Long approvalId, FinancialApproval.Decision decision, String reasonCode,
                           Long adminUserId, LocalDateTime decidedAt) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Operation(Long operationId, FinancialOperation.State state, String failureCode,
                            FinancialGateway.NtsState ntsState) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RefundItem(Long refundId, Long paymentId, BigDecimal requestedAmount,
                             PaymentRefundRequest.State state, LocalDateTime requestedAt,
                             Approval latestAdminDecision, Operation externalOperation,
                             boolean actualRefundCompleted, String reasonAvailability) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RefundDetail(RefundItem refund, PaymentItem payment) {}
}
