package com.capdi.backend.domain.payment.service;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.payment.dto.FinancialWorkflowResponse;
import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.gateway.FinancialGateway;
import com.capdi.backend.domain.payment.repository.*;
import com.capdi.backend.global.exception.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class AdminSettlementQueueService {
 private final EntityManager em;
 private final PaymentSourceRepository sources;
 private final ExpertSettlementAccountRepository accounts;
 private final FinancialOperationRepository operations;
 private final FinancialApprovalRepository approvals;
 private final PaymentRefundRequestRepository refunds;
 private final InternalPayoutRepository internalPayouts;
 private final FinancialGateway gateway;
 private final FinancialVault vault;
 private final ObjectMapper mapper;
 private final SandboxSettlementService sandbox;
 // Apply the filter before pagination; old selection rounds and unreceived services never enter this queue.
 private static final String FROM=" from SettlementBalance b, Payment p, Announcement a, ExpertProfile e where b.paymentId=p.id and p.announcementId=a.id and p.expertProfileId=e.id and p.selectionRound=a.selectionRound and p.status=com.capdi.backend.domain.payment.entity.PaymentStatus.PAID and a.status<>com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum.CANCELLED and a.progressStep in (com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum.STEP_6_RECEIVED,com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum.STEP_7_COMPLETED) and ((b.gross-b.refunded)*(1-b.platformRate)>0 or b.recoverable>0)";
 private static final String COMPLETE="b.paid>0 and b.paid>=(b.gross-b.refunded)-(case when b.simulationRounding=true or b.policyVersion='BASE_ALLOCATION_10_90_WHOLE_WON_V2' then floor((b.gross-b.refunded)*b.platformRate) else (b.gross-b.refunded)*b.platformRate end) and b.reserved=0 and b.recoverable=0 and b.held=false";
 public record Row(Long payment_id,String announcement_code,String title,String company_name,String client_name,
   String expert_name,BigDecimal gross,BigDecimal platform_amount,BigDecimal expert_amount,BigDecimal paid,
   BigDecimal reserved,BigDecimal remaining,String state,boolean simulated) {}
 public record Page(List<Row> items,long total,int page,int size) {}
 public record Account(Long id,long account_revision,String bank,String holder,String masked_number,String state,boolean kyc_verified) {}
 public record Detail(Row request,long balance_version,BigDecimal available,Account account,boolean provider_available,
   List<String> blockers,List<FinancialWorkflowResponse> approvals,List<FinancialWorkflowResponse> operations,boolean simulation_available,List<String> simulation_blockers,boolean simulation_supported,BigDecimal simulation_amount,BigDecimal simulation_platform_amount) {}
 public Page list(Long admin,String status,int page,int size) {
  admin(admin);
  if(!Set.of("PENDING","COMPLETED").contains(status) || page<0 || size<1 || size>100 || page>1000000)throw invalid();
  String where=FROM+(status.equals("COMPLETED")?" and ("+COMPLETE+")":" and not ("+COMPLETE+")");
  var rows=em.createQuery("select b,p,a,e"+where+" order by b.id desc",Object[].class).setFirstResult(page*size).setMaxResults(size).getResultList();
  long total=em.createQuery("select count(b)"+where,Long.class).getSingleResult();
  return new Page(rows.stream().map(this::row).toList(),total,page,size);
 }
 public Detail detail(Long admin,Long payment) {
  admin(admin);
  var tuple=em.createQuery("select b,p,a,e"+FROM+" and p.id=:payment",Object[].class).setParameter("payment",payment).getResultStream().findFirst()
    .orElseThrow(()->new CustomException(ErrorCode.NOT_FOUND));
  var b=(SettlementBalance)tuple[0];var p=(Payment)tuple[1];
  var latest=accounts.findFirstByExpertProfileIdOrderByAccountRevisionDesc(p.getExpertProfileId());
  Account account=latest.map(a->{
   try {
    var data=mapper.readTree(vault.open("account:"+a.getExpertProfileId()+":"+a.getAccountRevision(),a.getEncryptedDetails()));
    return new Account(a.getId(),a.getAccountRevision(),data.path("bank").asText(),data.path("holder").asText(),a.getMaskedNumber(),a.getState().name(),a.isKycVerified());
   } catch(CustomException ex){throw ex;} catch(Exception ex){throw new CustomException(ErrorCode.PAYMENT_EXECUTION_CONFLICT);}
  }).orElse(null);
  var history=operations.findByPaymentIdInAndKindOrderByIdDesc(List.of(payment),FinancialGateway.Kind.PAYOUT);
  var blocks=new ArrayList<String>();
  if(!gateway.canSubmit(FinancialGateway.Kind.PAYOUT))blocks.add("지급 서비스가 아직 연결되지 않았습니다.");
  if(account==null)blocks.add("전문가가 정산 계좌를 등록하지 않았습니다.");
  else if(!account.state().equals("VERIFIED") || !account.kyc_verified())blocks.add("계좌 및 예금주 확인이 완료되지 않았습니다.");
  if(b.isHeld() || !b.integralAllocation() || b.getRecoverable().signum()>0)blocks.add("환불 또는 정산 조건 확인으로 지급이 보류되었습니다.");
  if(b.available().signum()<=0)blocks.add("현재 지급 가능한 잔액이 없습니다.");
  if(refunds.findByPaymentId(payment).stream().anyMatch(r->!Set.of(PaymentRefundRequest.State.FAILED,PaymentRefundRequest.State.SUCCEEDED,PaymentRefundRequest.State.REJECTED).contains(r.getState())))blocks.add("처리 중인 환불 요청이 있습니다.");
  if(history.stream().anyMatch(o->o.getState()==FinancialOperation.State.READY || o.isSubmitClaimed() && Set.of(FinancialOperation.State.REQUESTED,FinancialOperation.State.PENDING,FinancialOperation.State.UNKNOWN,FinancialOperation.State.BLOCKED).contains(o.getState())))blocks.add("이미 생성된 지급 작업이 있습니다. 해당 작업의 상태를 확인해 주세요.");
  if(internalPayouts.findByPaymentIdOrderByIdDesc(payment).stream().anyMatch(o->o.getState()!=InternalPayout.State.FAILED && o.getState()!=InternalPayout.State.CANCELED))blocks.add("기존 정산 경로의 지급 이력이 있어 추가 지급할 수 없습니다.");
  var simulationBlocks=sandbox.blockers(p,b,latest.orElse(null));
  return new Detail(row(tuple),b.getVersion(),b.available(),account,gateway.canSubmit(FinancialGateway.Kind.PAYOUT),blocks,
   approvals.findByPaymentIdOrderByIdDesc(payment).stream().filter(a->a.getKind()==FinancialApproval.Kind.PAYOUT).map(a->FinancialWorkflowResponse.approval(a,gateway.canSubmit(FinancialGateway.Kind.PAYOUT))).toList(),
   history.stream().map(this::operationView).toList(),simulationBlocks.isEmpty(),simulationBlocks,sandbox.supportsSimulation(p),sandbox.simulationAmount(b),sandbox.simulationPlatform(b));
 }
 private FinancialWorkflowResponse operationView(FinancialOperation operation) {
  var response=FinancialWorkflowResponse.operation(operation).toBuilder();
  if(operation.isSimulatedPayout()){
   try {var data=mapper.readTree(vault.open("operation:"+operation.getReference(),operation.getEncryptedPayload()));response.amount(data.path("amount").decimalValue()).accountRevision(data.path("accountRevision").asLong());}
   catch(CustomException ex){throw ex;}catch(Exception ex){throw new CustomException(ErrorCode.PAYMENT_EXECUTION_CONFLICT);}
  }
  if(operation.getApprovalId()!=null)approvals.findById(operation.getApprovalId()).ifPresent(a->response.amount(a.getAmount()).accountRevision(a.getAccountRevision()));
  if(operation.getAccountId()!=null)accounts.findById(operation.getAccountId()).ifPresent(a->{
   try {
    var data=mapper.readTree(vault.open("account:"+a.getExpertProfileId()+":"+a.getAccountRevision(),a.getEncryptedDetails()));
    response.bank(data.path("bank").asText()).holder(data.path("holder").asText()).maskedNumber(a.getMaskedNumber());
   } catch(CustomException ex){throw ex;} catch(Exception ex){throw new CustomException(ErrorCode.PAYMENT_EXECUTION_CONFLICT);}
  });
  return response.build();
 }
 private Row row(Object[] tuple){
  var b=(SettlementBalance)tuple[0];var p=(Payment)tuple[1];var a=(Announcement)tuple[2];var e=(ExpertProfile)tuple[3];
  String state=b.isHeld() || b.getRecoverable().signum()>0 || !b.integralAllocation()?"ON_HOLD":completed(b)?"COMPLETED":b.getReserved().signum()>0?"PROCESSING":b.getPaid().signum()>0?"PARTIALLY_PAID":"PENDING";
  return new Row(p.getId(),a.getAnnouncementCode(),a.getDisplayTitle(),a.getClientInfo().getCompanyName(),a.getClientInfo().getRepresentativeName(),e.getUser().getName(),b.getGross(),b.platform(),b.expert(),b.getPaid(),b.getReserved(),b.available().add(b.getReserved()),state,sandbox.simulated(p.getId()));
 }
 static boolean completed(SettlementBalance b){return !b.isHeld() && b.integralAllocation() && b.getRecoverable().signum()==0 && b.expert().signum()>0 && b.getPaid().compareTo(b.expert())>=0 && b.getReserved().signum()==0;}
 private void admin(Long id){if(id==null || !sources.userType(id,false).orElse("").equals("ADMIN"))throw new CustomException(ErrorCode.FORBIDDEN);}
 private CustomException invalid(){return new CustomException(ErrorCode.INVALID_INPUT);}
}
