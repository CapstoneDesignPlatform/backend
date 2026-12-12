package com.capdi.backend.domain.payment.service;

import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.domain.payment.dto.AdminPaymentManagementDtos.*;
import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.gateway.FinancialGateway;
import com.capdi.backend.domain.payment.repository.*;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminPaymentManagementService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final PaymentRefundRequestRepository refunds;
    private final SettlementBalanceRepository balances;
    private final PaymentSettlementDraftRepository settlementDrafts;
    private final FinancialOperationRepository operations;
    private final FinancialApprovalRepository approvals;
    private final UserRepository users;
    private final com.capdi.backend.domain.client.repository.ClientRepository guestClients;
    private final ExpertProfileRepository experts;

    public Page<PaymentItem> payments(Long actor, Long paymentId, PaymentStatus status, PaymentMethod method,
                                      LocalDate paidFrom, LocalDate paidTo, int page, int size) {
        requireAdmin(actor);
        validateRange(paidFrom, paidTo);
        Pageable pageable = pageable(page, size);
        Instant from = paidFrom == null ? null : paidFrom.atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant until = paidTo == null ? null : paidTo.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        Specification<Payment> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (paymentId != null) predicates.add(cb.equal(root.get("id"), paymentId));
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (method != null) predicates.add(cb.equal(root.get("method"), method));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("paidAt"), from));
            if (until != null) predicates.add(cb.lessThan(root.get("paidAt"), until));
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<Payment> result = payments.findAll(spec, pageable);
        return mapPaymentPage(result);
    }

    public PaymentDetail payment(Long actor, Long id) {
        requireAdmin(actor);
        Payment payment = payments.findById(id).orElseThrow(() -> new CustomException(ErrorCode.PAYMENT_NOT_FOUND));
        PaymentItem item = mapPaymentPage(new PageImpl<>(List.of(payment))).getContent().getFirst();
        List<AttemptItem> history = attempts.findByPayment_IdOrderByAttemptNumberDesc(id).stream()
                .map(this::attemptItem).toList();
        return new PaymentDetail(item, history);
    }

    public Page<RefundItem> refunds(Long actor, Long refundId, Long paymentId, PaymentRefundRequest.State state,
                                    LocalDate requestedFrom, LocalDate requestedTo, int page, int size) {
        requireAdmin(actor);
        validateRange(requestedFrom, requestedTo);
        Pageable pageable = pageable(page, size);
        LocalDateTime from = requestedFrom == null ? null : requestedFrom.atStartOfDay();
        LocalDateTime until = requestedTo == null ? null : requestedTo.plusDays(1).atStartOfDay();
        Specification<PaymentRefundRequest> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (refundId != null) predicates.add(cb.equal(root.get("id"), refundId));
            if (paymentId != null) predicates.add(cb.equal(root.get("paymentId"), paymentId));
            if (state != null) predicates.add(cb.equal(root.get("state"), state));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            if (until != null) predicates.add(cb.lessThan(root.get("createdAt"), until));
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return mapRefundPage(refunds.findAll(spec, pageable));
    }

    public RefundDetail refund(Long actor, Long refundId) {
        requireAdmin(actor);
        PaymentRefundRequest refund = refunds.findById(refundId).orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
        Payment payment = payments.findById(refund.getPaymentId()).orElseThrow(() -> new CustomException(ErrorCode.PAYMENT_NOT_FOUND));
        PaymentItem paymentItem = mapPaymentPage(new PageImpl<>(List.of(payment))).getContent().getFirst();
        return new RefundDetail(mapRefunds(List.of(refund)).getFirst(), paymentItem);
    }

    private Page<PaymentItem> mapPaymentPage(Page<Payment> page) {
        List<Payment> content = page.getContent();
        if (content.isEmpty()) return page.map(p -> (PaymentItem) null);
        Set<Long> userIds = content.stream().map(Payment::getClientUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        var guestIds=content.stream().map(Payment::getGuestClientInfoId).filter(Objects::nonNull).distinct().toList();
        var guestMap=guestIds.isEmpty()?Map.<Long,com.capdi.backend.domain.client.entity.ClientInfo>of():guestClients.findAllById(guestIds).stream().collect(Collectors.toMap(com.capdi.backend.domain.client.entity.ClientInfo::getId,Function.identity()));
        Set<Long> profileIds = content.stream().map(Payment::getExpertProfileId).collect(Collectors.toSet());
        List<ExpertProfile> profileRows = experts.findAllById(profileIds);
        profileRows.stream().map(x -> x.getUser().getId()).forEach(userIds::add);
        List<User> userRows = new ArrayList<>(users.findAllById(userIds));
        Map<Long, User> userMap = userRows.stream().collect(Collectors.toMap(User::getId, Function.identity(), (a,b) -> a));
        Map<Long, ExpertProfile> profileMap = profileRows.stream().collect(Collectors.toMap(ExpertProfile::getId, Function.identity()));
        List<Long> ids = content.stream().map(Payment::getId).toList();
        Map<Long, PaymentAttempt> latestAttempts = new HashMap<>();
        for (PaymentAttempt attempt : attempts.findByPayment_IdInOrderByPayment_IdAscAttemptNumberDesc(ids))
            latestAttempts.putIfAbsent(attempt.getPayment().getId(), attempt);
        Map<Long, SettlementBalance> balanceMap = balances.findByPaymentIdIn(ids).stream()
                .collect(Collectors.toMap(SettlementBalance::getPaymentId, Function.identity()));
        Map<Long, PaymentSettlementDraft> draftMap = settlementDrafts.findByPaymentIdIn(ids).stream()
                .collect(Collectors.toMap(PaymentSettlementDraft::getPaymentId, Function.identity()));
        Map<Long, FinancialOperation> payoutOperations = new HashMap<>();
        for (FinancialOperation operation : operations.findByPaymentIdInAndKindOrderByIdDesc(ids, FinancialGateway.Kind.PAYOUT))
            payoutOperations.putIfAbsent(operation.getPaymentId(), operation);
        Map<Long, List<RefundSummaryRow>> refundRows = new HashMap<>();
        for (PaymentRefundRequestRepository.RefundAggregate row : refunds.summarizeByPaymentIds(ids)) {
            refundRows.computeIfAbsent(row.getPaymentId(), ignored -> new ArrayList<>())
                    .add(new RefundSummaryRow(row.getState(), row.getRequestCount(), row.getAmount()));
        }
        List<PaymentItem> mapped = content.stream().map(p -> {
            User client = userMap.get(p.getClientUserId());
            var guest=p.getGuestClientInfoId()==null?null:guestMap.get(p.getGuestClientInfoId());
            ExpertProfile profile = profileMap.get(p.getExpertProfileId());
            User expertUser = profile == null ? null : userMap.get(profile.getUser().getId());
            PaymentSettlementDraft draft = draftMap.get(p.getId());
            BigDecimal platform = draft == null
                    ? p.getAmount().multiply(p.getPlatformFeeRate()).setScale(SettlementPolicyV1.VERSION.equals(p.getFeePolicyVersion())?0:2,SettlementPolicyV1.VERSION.equals(p.getFeePolicyVersion())?RoundingMode.DOWN:RoundingMode.UNNECESSARY)
                    : draft.getPlatformAmount();
            BigDecimal expert = draft == null ? p.getAmount().subtract(platform) : draft.getExpertAmount();
            return new PaymentItem(p.getId(), p.getOrderId(), p.getAnnouncementCode(),
                    new Party(p.getClientUserId(),client!=null?client.getName():guest!=null?guest.getRepresentativeName():null,null,guest==null?null:guest.getCompanyName()),
                    new Party(expertUser == null ? null : expertUser.getId(), expertUser == null ? null : expertUser.getName(),
                            p.getExpertProfileId(), profile == null ? null : profile.getBusinessName()),
                    p.getAmount(), p.getCurrency(), p.getMethod(), p.getStatus(), p.getPaidAt(), p.getCreatedAt(),
                    p.getFeePolicyVersion(), platform, expert,
                    Optional.ofNullable(latestAttempts.get(p.getId())).map(PaymentAttempt::getStatus).orElse(null),
                    settlement(balanceMap.get(p.getId()), draftMap.get(p.getId()), payoutOperations.get(p.getId()),
                            platform, expert), refundSummary(refundRows.get(p.getId())));
        }).toList();
        return new PageImpl<>(mapped, page.getPageable(), page.getTotalElements());
    }

    private Settlement settlement(SettlementBalance b, PaymentSettlementDraft draft, FinancialOperation payout,
                                  BigDecimal platformSnapshot, BigDecimal expertSnapshot) {
        if (b == null && draft == null && payout == null) return null;
        return new Settlement(b == null ? draft == null ? null : draft.getGross() : b.getGross(),
                b == null ? null : b.getRefunded(), b == null ? null : b.getReserved(),
                b == null ? null : b.getPaid(), b == null ? null : b.getRecoverable(),
                b == null ? null : b.available(), b == null ? draft != null : b.isHeld(),
                b == null ? null : b.getVersion(), b != null ? b.getPolicyVersion() : draft == null ? null : draft.getPolicyVersion(),
                draft == null ? null : draft.getState(), payout == null ? null : payout.getState(),
                draft == null ? platformSnapshot : draft.getPlatformAmount(),
                draft == null ? expertSnapshot : draft.getExpertAmount());
    }

    private RefundSummary refundSummary(List<RefundSummaryRow> rows) {
        if (rows == null || rows.isEmpty()) return new RefundSummary(0, BigDecimal.ZERO.setScale(2), List.of());
        long count = rows.stream().mapToLong(RefundSummaryRow::count).sum();
        BigDecimal amount = rows.stream().map(RefundSummaryRow::amount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new RefundSummary(count, amount, rows.stream().map(r -> new StateAmount(r.state(), r.count(), r.amount())).toList());
    }

    private Page<RefundItem> mapRefundPage(Page<PaymentRefundRequest> page) {
        return new PageImpl<>(mapRefunds(page.getContent()), page.getPageable(), page.getTotalElements());
    }

    private List<RefundItem> mapRefunds(List<PaymentRefundRequest> rows) {
        if (rows.isEmpty()) return List.of();
        List<Long> ids = rows.stream().map(PaymentRefundRequest::getId).toList();
        Map<Long, FinancialOperation> operationMap = operations.findByRefundRequestIdIn(ids).stream()
                .collect(Collectors.toMap(FinancialOperation::getRefundRequestId, Function.identity(), (a,b) -> a));
        Map<Long, FinancialApproval> latestApproval = new HashMap<>();
        for (FinancialApproval approval : approvals.findByRefundRequestIdInOrderByIdDesc(ids))
            latestApproval.putIfAbsent(approval.getRefundRequestId(), approval);
        return rows.stream().map(r -> {
            FinancialOperation op = operationMap.get(r.getId());
            FinancialApproval approval = latestApproval.get(r.getId());
            Operation opDto = op == null ? null : new Operation(op.getId(), op.getState(), op.getFailureCode(), op.getNtsState());
            Approval approvalDto = approval == null ? null : new Approval(approval.getId(), approval.getDecision(),
                    approval.getReasonCode(), approval.getAdminUserId(), approval.getCreatedAt());
            boolean complete = r.getState() == PaymentRefundRequest.State.SUCCEEDED
                    && op != null && op.getState() == FinancialOperation.State.SUCCEEDED
                    && op.getKind() == FinancialGateway.Kind.REFUND;
            return new RefundItem(r.getId(), r.getPaymentId(), r.getAmount(), r.getState(), r.getCreatedAt(),
                    approvalDto, opDto, complete, "NOT_STORED_BY_CURRENT_SCHEMA");
        }).toList();
    }

    private AttemptItem attemptItem(PaymentAttempt a) {
        return new AttemptItem(a.getId(), a.getAttemptNumber(), a.getStatus(), a.getMethod(), a.getCurrency(),
                a.getChargeAmount(), a.getEnvironment(), a.getFailure(), a.getCreatedAt());
    }

    private Pageable pageable(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new CustomException(ErrorCode.INVALID_INPUT);
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    }

    private void validateRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) throw new CustomException(ErrorCode.INVALID_INPUT);
    }

    private void requireAdmin(Long actor) {
        if (actor == null || users.findById(actor).map(User::getUserType).filter(t -> t.name().equals("ADMIN")).isEmpty())
            throw new AccessDeniedException("Administrator role required");
    }

    private record RefundSummaryRow(PaymentRefundRequest.State state, long count, BigDecimal amount) {}
}
