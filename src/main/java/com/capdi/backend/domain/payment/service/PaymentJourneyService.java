package com.capdi.backend.domain.payment.service;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.payment.dto.PaymentResponse;
import com.capdi.backend.domain.payment.dto.PaymentAttemptResponse;
import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.gateway.FinancialGateway;
import com.capdi.backend.domain.payment.gateway.portone.PortOneV2Gateway;
import com.capdi.backend.domain.payment.repository.*;
import com.capdi.backend.global.exception.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.Objects;

/** Read-only recovery by announcement. Visiting a page never creates an order or a payout. */
@Service @RequiredArgsConstructor @Transactional(readOnly = true)
public class PaymentJourneyService {
    private final AnnouncementRepository announcements;
    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final SettlementBalanceRepository balances;
    private final PaymentSourceRepository sources;
    private final FinancialGateway financialGateway;
    private final JdbcTemplate jdbc;
    private final SandboxSettlementService sandbox;

    public record Settlement(String state, BigDecimal gross, BigDecimal platform_amount,
        BigDecimal expert_amount, BigDecimal paid, BigDecimal reserved, BigDecimal available,
        String policy_version,boolean simulated) {}
    public record Context(String announcement_code, long selection_round, int progress_step,
        PaymentResponse payment, PaymentAttemptResponse attempt, String pg_payment_id,
        Settlement settlement) {}

    public Context read(Long user, String code) {
        String role = user == null ? "" : sources.userType(user, false).orElse("");
        if (!java.util.Set.of("CLIENT", "EXPERT", "ADMIN").contains(role)) throw forbidden();
        var a = announcements.findByAnnouncementCode(code)
            .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        if (role.equals("CLIENT") && !a.isOwnedBy(user)) throw forbidden();
        if (role.equals("EXPERT") && !Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT COUNT(*) = 1 FROM bids WHERE announcement_code=? AND expert_user_id=? AND status='SELECTED'",
            Boolean.class, code, user))) throw forbidden();
        var p = payments.findByAnnouncementIdAndSelectionRoundOrderByIdDesc(a.getId(), a.getSelectionRound())
            .stream().findFirst().orElse(null);
        if (p == null) return new Context(code, a.getSelectionRound(), a.getProgressStep().getStepNumber(),
            null, null, null, new Settlement("PAYMENT_REQUIRED", null, null, null, null, null, null, null,false));
        if (role.equals("CLIENT") && !Objects.equals(user, p.getClientUserId())) throw forbidden();
        if (role.equals("EXPERT") && !Objects.equals(p.getExpertProfileId(), sources.expertProfileId(user).orElse(null))) throw forbidden();
        var attempt = p.getActiveAttemptId() == null ? null : attempts.findById(p.getActiveAttemptId())
            .filter(x -> x.getPayment().getId().equals(p.getId())).orElse(null);
        boolean payer = role.equals("CLIENT");
        return new Context(code, a.getSelectionRound(), a.getProgressStep().getStepNumber(), PaymentResponse.from(p),
            payer && attempt != null ? PaymentAttemptResponse.from(attempt, p) : null,
            payer && attempt != null ? PortOneV2Gateway.paymentId(attempt.reference()) : null,
            settlement(a, p));
    }

    public Context readGuest(PaymentActor actor,String code){
        actor.require(sources,false);
        var a=announcements.findByAnnouncementCode(code).orElseThrow(()->new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        if(!actor.isGuest() || !a.isGuestOwnedBy(actor.verifiedPhone()) || !java.util.Objects.equals(a.getClientInfo().getId(),actor.guestClientInfoId()))throw forbidden();
        var p=payments.findByAnnouncementIdAndSelectionRoundOrderByIdDesc(a.getId(),a.getSelectionRound()).stream().findFirst().orElse(null);
        if(p==null)return new Context(code,a.getSelectionRound(),a.getProgressStep().getStepNumber(),null,null,null,new Settlement("PAYMENT_REQUIRED",null,null,null,null,null,null,null,false));
        if(!actor.owns(p))throw forbidden();
        var attempt=p.getActiveAttemptId()==null?null:attempts.findById(p.getActiveAttemptId()).filter(x->x.getPayment().getId().equals(p.getId())).orElse(null);
        return new Context(code,a.getSelectionRound(),a.getProgressStep().getStepNumber(),PaymentResponse.from(p),attempt==null?null:PaymentAttemptResponse.from(attempt,p),attempt==null?null:PortOneV2Gateway.paymentId(attempt.reference()),settlement(a,p));
    }
    private Settlement settlement(Announcement a, Payment p) {
        if (p.getStatus() != PaymentStatus.PAID)
            return new Settlement("PAYMENT_REQUIRED", p.getAmount(), null, null, null, null, null, p.getFeePolicyVersion(),false);
        var b = balances.findByPaymentId(p.getId()).orElse(null);
        String state;
        if (a.getProgressStep().getStepNumber() < 6) state = "AWAITING_RECEIPT";
        else if (b == null) state = "PENDING_REVIEW";
        else if (b.isHeld() || !b.integralAllocation()) state = "ON_HOLD";
        else if (b.getPaid().signum() > 0 && b.available().signum() == 0 && b.getReserved().signum() == 0) state = "PAID";
        else if (b.getReserved().signum() > 0) state = "PROCESSING";
        else if (!financialGateway.canSubmit(FinancialGateway.Kind.PAYOUT)) state = "PENDING_EXTERNAL_PROVIDER";
        else state = "PENDING_REVIEW";
        return new Settlement(state, p.getAmount(), b == null ? null : b.platform(), b == null ? null : b.expert(),
            b == null ? null : b.getPaid(), b == null ? null : b.getReserved(), b == null ? null : b.available(), b == null ? p.getFeePolicyVersion() : b.getPolicyVersion(),sandbox.simulated(p.getId()));
    }
    private CustomException forbidden() { return new CustomException(ErrorCode.FORBIDDEN); }
}
