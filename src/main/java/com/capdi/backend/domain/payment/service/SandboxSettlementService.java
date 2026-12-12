package com.capdi.backend.domain.payment.service;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.payment.dto.FinancialWorkflowResponse;
import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.gateway.FinancialGateway;
import com.capdi.backend.domain.payment.repository.*;
import com.capdi.backend.global.exception.*;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.*;
import static com.capdi.backend.domain.payment.entity.FinancialLedgerEntry.Bucket.*;

/** Local accounting exercise for a successfully paid TEST/SANDBOX attempt; never calls a provider. */
@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class SandboxSettlementService {
 public static final String PROVIDER="LOCAL_SIMULATION";
 private final EntityManager em;
 private final PaymentSourceRepository sources;
 private final PaymentRepository payments;
 private final SettlementBalanceRepository balances;
 private final ExpertSettlementAccountRepository accounts;
 private final FinancialOperationRepository operations;
 private final FinancialApprovalRepository approvals;
 private final InternalPayoutRepository internalPayouts;
 private final PaymentRefundRequestRepository refunds;
 private final FinancialLedgerEntryRepository ledger;
 private final FinancialOperationAuditRepository audits;
 private final SettlementCompletionGuard completionGuard;
 private final FinancialVault vault;
 private final ObjectMapper mapper;
 private final Clock clock;
 public record Request(@JsonProperty("expected_balance_version") @NotNull @PositiveOrZero Long balanceVersion,
   @JsonProperty("account_id") @NotNull @Positive Long accountId,
   @JsonProperty("expected_account_revision") @NotNull @Positive Long accountRevision,
   @NotNull @Positive @Digits(integer=13,fraction=0) BigDecimal amount) {}
 public boolean simulated(Long payment){return operations.existsByPaymentIdAndProviderCodeAndState(payment,PROVIDER,FinancialOperation.State.SUCCEEDED);}
 public List<String> blockers(Payment p,SettlementBalance b,ExpertSettlementAccount account) {
  var reasons=new ArrayList<String>();
  if(!testAttempt(p))reasons.add("성공한 테스트·샌드박스 결제에만 모의 정산을 사용할 수 있습니다.");
  if(account==null)reasons.add("전문가 정산 계좌를 먼저 등록해 주세요.");
  if((b.isHeld() || !b.integralAllocation()) && !roundingOnlyHold(b) || b.getRecoverable().signum()>0)reasons.add("정산 보류 또는 환불 확인이 필요합니다.");
  if(b.available().signum()<=0 || b.getReserved().signum()>0 || b.getPaid().signum()>0)reasons.add("이미 지급되었거나 지급 처리 중인 정산입니다.");
  if(refunds.findByPaymentId(p.getId()).stream().anyMatch(r->!Set.of(PaymentRefundRequest.State.FAILED,PaymentRefundRequest.State.SUCCEEDED,PaymentRefundRequest.State.REJECTED).contains(r.getState())))reasons.add("처리 중인 환불 요청이 있습니다.");
  if(operations.findByPaymentIdInAndKindOrderByIdDesc(List.of(p.getId()),FinancialGateway.Kind.PAYOUT).stream().anyMatch(o->o.getState()!=FinancialOperation.State.FAILED && !(o.getState()==FinancialOperation.State.BLOCKED && !o.isSubmitClaimed())))reasons.add("기존 지급 작업이 있어 모의 정산을 추가 실행할 수 없습니다.");
  if(internalPayouts.findByPaymentIdOrderByIdDesc(p.getId()).stream().anyMatch(o->o.getState()!=InternalPayout.State.FAILED && o.getState()!=InternalPayout.State.CANCELED))reasons.add("기존 정산 경로의 지급 이력이 있습니다.");
  var latestApproval=approvals.findByPaymentIdOrderByIdDesc(p.getId()).stream().filter(a->a.getKind()==FinancialApproval.Kind.PAYOUT).findFirst();
  if(latestApproval.isPresent() && latestApproval.get().getDecision()!=FinancialApproval.Decision.APPROVED)reasons.add("관리자가 보류 또는 거절한 지급입니다. 검토를 먼저 완료해 주세요.");
  return reasons;
 }
 public BigDecimal simulationAmount(SettlementBalance b){return b.net().subtract(simulationPlatform(b));}
 public BigDecimal simulationPlatform(SettlementBalance b){return b.net().multiply(b.getPlatformRate()).setScale(0,RoundingMode.DOWN);}
 public boolean supportsSimulation(Payment p){return testAttempt(p);}
 private boolean roundingOnlyHold(SettlementBalance b){return !b.integralAllocation() && b.getRefunded().signum()==0 && b.getPaid().signum()==0 && b.getReserved().signum()==0 && b.getRecoverable().signum()==0;}

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public FinancialWorkflowResponse simulate(Long admin,Long payment,Request body) {
  if(admin==null || !"ADMIN".equals(sources.userType(admin,false).orElse("")))throw new CustomException(ErrorCode.FORBIDDEN);
  var p=payments.lockById(payment).orElseThrow(()->new CustomException(ErrorCode.NOT_FOUND));em.refresh(p,LockModeType.PESSIMISTIC_WRITE);
  if(!testAttempt(p))throw conflict();
  completionGuard.requireCompleted(p.getAnnouncementId());
  var announcement=em.find(Announcement.class,p.getAnnouncementId());em.refresh(announcement);
  if(announcement.getStatus()==com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum.CANCELLED || announcement.getSelectionRound()!=p.getSelectionRound())throw conflict();
  // The payment row serializes retries and simultaneous administrators.
  var existing=operations.findByPaymentIdInAndKindOrderByIdDesc(List.of(payment),FinancialGateway.Kind.PAYOUT).stream().filter(FinancialOperation::isSimulatedPayout).findFirst();
  if(existing.isPresent()) {
   var old=existing.get();var payload=payload(old);
   if(!Objects.equals(old.getAccountId(),body.accountId()) || old.getSourceVersion()!=body.balanceVersion()
      || payload.path("accountRevision").asLong()!=body.accountRevision() || payload.path("amount").decimalValue().compareTo(body.amount())!=0)throw conflict();
   return view(old);
  }
  var expert=em.find(ExpertProfile.class,p.getExpertProfileId());
  if(expert==null || !"EXPERT".equals(sources.userType(expert.getUser().getId(),true).orElse("")))throw conflict();
  var account=accounts.findFirstByExpertProfileIdOrderByAccountRevisionDesc(p.getExpertProfileId()).orElseThrow(this::conflict);em.refresh(account,LockModeType.PESSIMISTIC_WRITE);
  var b=balances.findByPaymentId(payment).orElseThrow(this::conflict);em.refresh(b,LockModeType.PESSIMISTIC_WRITE);
  if(!blockers(p,b,account).isEmpty() || b.getVersion()!=body.balanceVersion() || !account.getId().equals(body.accountId())
     || account.getAccountRevision()!=body.accountRevision() || simulationAmount(b).compareTo(body.amount())!=0)throw conflict();
  long requestedBalanceVersion=b.getVersion();
  BigDecimal originalPlatform=b.platform();
  b.prepareSimulationRounding();
  var approval=approvals.saveAndFlush(FinancialApproval.create(admin,payment,null,account,requestedBalanceVersion,body.amount(),
    FinancialApproval.Kind.PAYOUT,FinancialApproval.Decision.APPROVED,"SANDBOX_SIMULATION"));
  String reference="fin_"+UUID.randomUUID();
  var data=mapper.createObjectNode().put("amount",body.amount()).put("accountRevision",account.getAccountRevision()).put("simulation",true).put("roundingPolicy","SIMULATION_PLATFORM_FLOOR_V1");
  String raw=data.toString();
  var operation=FinancialOperation.create(reference,FinancialGateway.Kind.PAYOUT,new FinancialGateway.Identity(PROVIDER,"LOCAL","LOCAL","SIMULATION"),
    payment,null,null,account.getId(),approval.getId(),null,requestedBalanceVersion,vault.fingerprint("sandbox-payout:"+payment),vault.fingerprint(raw),vault.seal("operation:"+reference,raw),clock.instant());
  operation.completeSimulation();operation=operations.saveAndFlush(operation);
  b.reserve(body.amount());b.paid(body.amount());balances.flush();
  BigDecimal roundingDelta=b.platform().subtract(originalPlatform);
  if(roundingDelta.signum()!=0)ledger.saveAllAndFlush(List.of(
    FinancialLedgerEntry.line(payment,operation.getId(),"simulation:"+operation.getId()+":rounding",PLATFORM_FEE,roundingDelta),
    FinancialLedgerEntry.line(payment,operation.getId(),"simulation:"+operation.getId()+":rounding",EXPERT_PAYABLE,roundingDelta.negate())));
  ledger.saveAllAndFlush(List.of(
    FinancialLedgerEntry.line(payment,operation.getId(),"simulation:"+operation.getId()+":reserve",EXPERT_PAYABLE,body.amount().negate()),
    FinancialLedgerEntry.line(payment,operation.getId(),"simulation:"+operation.getId()+":reserve",PAYOUT_RESERVED,body.amount()),
    FinancialLedgerEntry.line(payment,operation.getId(),"simulation:"+operation.getId()+":paid",PAYOUT_RESERVED,body.amount().negate()),
    FinancialLedgerEntry.line(payment,operation.getId(),"simulation:"+operation.getId()+":paid",PAYOUT_PAID,body.amount())));
  audits.saveAndFlush(FinancialOperationAudit.record(operation.getId(),admin,"SANDBOX_SIMULATED","SUCCEEDED"));
  return view(operation);
 }
 private boolean testAttempt(Payment p) {
  if(p.getStatus()!=PaymentStatus.PAID || p.getActiveAttemptId()==null)return false;
  var a=em.find(PaymentAttempt.class,p.getActiveAttemptId());
  return a!=null && a.getPayment().getId().equals(p.getId()) && a.getStatus()==PaymentAttemptStatus.SUCCEEDED
    && a.getFailure()==PaymentProcessingFailure.NONE && Set.of(PaymentEnvironment.TEST,PaymentEnvironment.SANDBOX).contains(a.getEnvironment());
 }
 private com.fasterxml.jackson.databind.JsonNode payload(FinancialOperation o){
  try{return mapper.readTree(vault.open("operation:"+o.getReference(),o.getEncryptedPayload()));}
  catch(CustomException ex){throw ex;}catch(Exception ex){throw conflict();}
 }
 private FinancialWorkflowResponse view(FinancialOperation o){var data=payload(o);return FinancialWorkflowResponse.operation(o).toBuilder().amount(data.path("amount").decimalValue()).accountRevision(data.path("accountRevision").asLong()).build();}
 private CustomException conflict(){return new CustomException(ErrorCode.PAYMENT_EXECUTION_CONFLICT);}
}
