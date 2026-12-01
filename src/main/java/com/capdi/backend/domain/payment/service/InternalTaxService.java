package com.capdi.backend.domain.payment.service;
import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.dto.InternalTaxRequests;
import com.capdi.backend.domain.payment.dto.AdminTaxDocumentListItem;
import com.capdi.backend.domain.payment.repository.*;
import com.capdi.backend.domain.payment.config.FinancialPolicy;
import com.capdi.backend.domain.payment.gateway.FinancialGateway;
import com.capdi.backend.domain.payment.util.PaymentProcessingKeys;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.global.exception.*;
import jakarta.persistence.EntityManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class InternalTaxService {
 private final PaymentSourceRepository sources;private final PaymentRepository payments;
 private final InternalTaxDocumentRepository documents;private final InternalTaxItemRepository items;
 private final FinancialSnapshotGuard snapshotGuard;
 private final InternalTaxExecutionPersistenceService execution;
 private final InternalTaxExecutionRepository executions;private final ExpertSettlementProfileRepository profiles;private final SettlementBalanceRepository balances;
 private final FinancialAuditEventRepository events;
 private final FinancialTaxInvoiceRepository invoices;
 private final SettlementCompletionGuard completionGuard;
 private final BillingPartySnapshotRepository parties;private final FinancialPolicy policy;private final EntityManager em;
 private final FinancialVault vault;private final ObjectMapper mapper;
 public record ItemView(int line_number,String item_code,BigDecimal supply,BigDecimal vat){}
 public record View(Long id,Long payment_id,Long original_document_id,PaymentTaxInvoiceDraft.Kind kind,
  InternalTaxDocument.State state,BigDecimal supply,BigDecimal vat,BigDecimal total,long version,
  boolean legally_issued,boolean issuance_executable,FinancialGateway.NtsState nts_state,List<ItemView> items,boolean snapshot_current,Long revision_of_id,boolean superseded,
  Long financial_operation_id,String canonical_operation_state,LocalDate write_date,
  AdminTaxDocumentListItem.Party supplier,AdminTaxDocumentListItem.Party recipient,
  FinancialTaxInvoice.Taxation taxation,FinancialTaxInvoice.Modification modification,
  Long financial_invoice_id,String external_document_id,String failure_code){}
 @Transactional public View create(Long admin,Long payment,String rawKey,InternalTaxRequests.Draft body){return createDraft(admin,payment,rawKey,body,null);}
 private View createDraft(Long admin,Long payment,String rawKey,InternalTaxRequests.Draft body,Long revisionOf){
  role(admin);var p=payments.lockById(payment).orElseThrow(this::missing);em.refresh(p);if(p.getStatus()!=PaymentStatus.PAID)throw conflict();completionGuard.requireCompleted(p.getAnnouncementId());
  String key=PaymentProcessingKeys.requestKey(rawKey);
  String scope=revisionOf!=null?PaymentProcessingKeys.digest("REVISION:"+revisionOf+":"+key):PaymentProcessingKeys.digest(body.originalDocumentId()==null?"BASE:"+payment+":"+body.kind():"CORRECTION:"+body.originalDocumentId()+":"+key);
  String hash=PaymentProcessingKeys.digest(body.toString());
  var old=documents.findByScopeKey(scope);
  if(old.isPresent()){if(!old.get().getRequestHash().equals(hash))throw new CustomException(ErrorCode.PAYMENT_IDEMPOTENCY_CONFLICT);return view(old.get());}
  var supplier=parties.findById(body.supplierSnapshotId()).orElseThrow(this::missing);
  var recipient=parties.findById(body.recipientSnapshotId()).orElseThrow(this::missing);
  Long expert=em.find(ExpertProfile.class,p.getExpertProfileId()).getUser().getId();
  if(body.kind()==PaymentTaxInvoiceDraft.Kind.EXPERT_TO_CLIENT){
   if(supplier.getRole()!=BillingPartySnapshot.Role.EXPERT || !Objects.equals(supplier.getSubjectUserId(),expert)
    || recipient.getRole()!=BillingPartySnapshot.Role.CLIENT || !Objects.equals(recipient.getSubjectUserId(),p.getClientUserId()))throw conflict();
  }else if(supplier.getRole()!=BillingPartySnapshot.Role.PLATFORM || recipient.getRole()!=BillingPartySnapshot.Role.EXPERT || !Objects.equals(recipient.getSubjectUserId(),expert))throw conflict();
  if(body.originalDocumentId()!=null){
   var original=documents.findById(body.originalDocumentId()).orElseThrow(this::missing);
   if(!original.getPaymentId().equals(payment) || original.getKind()!=body.kind() || !original.getSupplierSnapshotId().equals(supplier.getId())
    || !original.getRecipientSnapshotId().equals(recipient.getId()) || original.getOriginalDocumentId()!=null)throw conflict();
   // This remains a correction draft. It cannot become a legally issued correction until original issuance is verified.
  }
  BigDecimal supply=body.items().stream().map(InternalTaxRequests.Item::supply).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal vat=body.items().stream().map(InternalTaxRequests.Item::vat).reduce(BigDecimal.ZERO,BigDecimal::add);
  if(supply.compareTo(body.supply())!=0 || vat.compareTo(body.vat())!=0)throw invalid();
  InternalTaxDocument d;
  try{d=InternalTaxDocument.draft(payment,scope,hash,body.originalDocumentId(),supplier.getId(),recipient.getId(),body.kind(),body.taxation(),body.modification(),body.writeDate(),body.supply(),body.vat(),body.total());}
  catch(IllegalArgumentException ex){throw invalid();}
  d.revisionOf(revisionOf);var balance=balances.findByPaymentId(payment);if(balance.isPresent()){em.refresh(balance.get());d.captureBalance(balance.get().getVersion());}
  d.captureProfile(profiles.findFirstByExpertProfileIdOrderByRevisionDesc(p.getExpertProfileId()).map(ExpertSettlementProfile::getId).orElse(null));
  if(d.getProfileId()!=null)d.captureProfileReview(profiles.findById(d.getProfileId()).map(v->snapshotGuard.latestReviewId(v,false)).orElse(null));
  d=documents.saveAndFlush(d);int line=1;
  for(var item:body.items())items.save(InternalTaxItem.line(d.getId(),line++,item.itemCode(),item.supply(),item.vat()));
  items.flush();events.save(FinancialAuditEvent.record(null,null,null,admin,"tax-draft:"+d.getId(),"DRAFT_CREATED",d.getState().name()).document(d.getId()).evidence(null,d.getRequestHash()));return view(d);
 }
 @Transactional public View review(Long admin,Long id,InternalTaxRequests.Review request){
  role(admin);var d=documents.findById(id).orElseThrow(this::missing);payments.lockById(d.getPaymentId()).orElseThrow(this::missing);em.refresh(d);
  if(d.isSuperseded() || executions.findByDocumentId(id).isPresent())throw conflict();
  if(d.getVersion()!=request.expectedVersion()){if(d.getVersion()==request.expectedVersion()+1 && Objects.equals(d.getReviewerId(),admin) && Objects.equals(d.getReasonCode(),request.reasonCode()) && (request.approve()?d.getState()!=InternalTaxDocument.State.REJECTED:d.getState()==InternalTaxDocument.State.REJECTED))return view(d);throw conflict();}
  // Legal party authority, VAT and correction eligibility are not established by a local review.
  try{d.review(admin,request.approve(),request.reasonCode(),execution.documentReviewAllows(d,true));d.recordPolicy(policy.taxPolicyVersion());}catch(IllegalStateException ex){throw conflict();}
  documents.flush();events.save(FinancialAuditEvent.record(null,null,null,admin,"tax-review:"+d.getId()+":"+d.getVersion(),"DOCUMENT_REVIEW",d.getState().name()).document(d.getId()).evidence(request.reasonCode(),d.getRequestHash()));return view(d);
 }


 @Transactional public View revise(Long admin,Long id,String key,long expectedVersion,InternalTaxRequests.Draft body){
  role(admin);var old=documents.findById(id).orElseThrow(this::missing);payments.lockById(old.getPaymentId()).orElseThrow(this::missing);em.refresh(old);
  String scope=PaymentProcessingKeys.digest("REVISION:"+id+":"+PaymentProcessingKeys.requestKey(key));
  var prior=documents.findByScopeKey(scope);if(prior.isPresent()){if(!prior.get().getRequestHash().equals(PaymentProcessingKeys.digest(body.toString())))throw conflict();return view(prior.get());}
  if(old.isSuperseded() || old.getVersion()!=expectedVersion || executions.findByDocumentId(id).isPresent() || body.kind()!=old.getKind()
   || !Objects.equals(body.supplierSnapshotId(),old.getSupplierSnapshotId()) || !Objects.equals(body.recipientSnapshotId(),old.getRecipientSnapshotId()) || !Objects.equals(body.originalDocumentId(),old.getOriginalDocumentId()))throw conflict();
  var result=createDraft(admin,old.getPaymentId(),key,body,id);old.supersede();documents.flush();
  events.save(FinancialAuditEvent.record(null,null,null,admin,"tax-superseded:"+id,"DRAFT_SUPERSEDED",old.getState().name()).document(id));return result;
 }
 @Transactional public View refreshSnapshot(Long admin,Long id,long expectedVersion){
  role(admin);var d=documents.findById(id).orElseThrow(this::missing);var p=payments.lockById(d.getPaymentId()).orElseThrow(this::missing);em.refresh(d);
  if(d.isSuperseded() || executions.findByDocumentId(id).isPresent() || d.getVersion()!=expectedVersion)throw conflict();
  var b=balances.findByPaymentId(p.getId()).orElseThrow(this::missing);em.refresh(b);
  var profile=profiles.findFirstByExpertProfileIdOrderByRevisionDesc(p.getExpertProfileId()).orElseThrow(this::missing);
  d.refreshSource(b.getVersion(),profile.getId());d.captureProfileReview(snapshotGuard.latestReviewId(profile,true));documents.flush();
  events.save(FinancialAuditEvent.record(null,null,null,admin,"tax-refresh:"+d.getId()+":"+d.getVersion(),"SOURCE_REFRESHED",d.getState().name()).document(d.getId()).evidence(null,d.getRequestHash()));return view(d);
 }
 public List<FinancialAuditEvent> history(Long admin,Long id){readRole(admin);documents.findById(id).orElseThrow(this::missing);return events.findByDocumentIdOrderByIdAsc(id);}
 public View read(Long admin,Long id){readRole(admin);return view(documents.findById(id).orElseThrow(this::missing));}
 public List<View> list(Long admin,Long payment){readRole(admin);return documents.findByPaymentIdOrderByIdDesc(payment).stream().map(this::view).toList();}
 public Page<AdminTaxDocumentListItem> search(Long admin,PaymentTaxInvoiceDraft.Kind kind,InternalTaxDocument.State state,
        Long paymentId,String businessQuery,LocalDate writeDateFrom,LocalDate writeDateTo,int page,int size){
  readRole(admin);
  if(page<0 || size<1 || size>100 || writeDateFrom!=null && writeDateTo!=null && writeDateFrom.isAfter(writeDateTo))throw invalid();
  Specification<InternalTaxDocument> spec=(root,query,cb)->{
   var predicates=new ArrayList<jakarta.persistence.criteria.Predicate>();
   if(kind!=null)predicates.add(cb.equal(root.get("kind"),kind));
   if(state!=null)predicates.add(cb.equal(root.get("state"),state));
   if(paymentId!=null)predicates.add(cb.equal(root.get("paymentId"),paymentId));
   if(writeDateFrom!=null)predicates.add(cb.greaterThanOrEqualTo(root.get("writeDate"),writeDateFrom));
   if(writeDateTo!=null)predicates.add(cb.lessThanOrEqualTo(root.get("writeDate"),writeDateTo));
   return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
  };
  Sort newest=Sort.by(Sort.Order.desc("createdAt"),Sort.Order.desc("id"));
  PageRequest pageable=PageRequest.of(page,size,newest);
  if(businessQuery==null || businessQuery.isBlank())return documents.findAll(spec,pageable).map(this::adminItem);
  // Party snapshots are encrypted, so text search is performed only after decrypting the authorized result set.
  String query=businessQuery.trim().toLowerCase(Locale.ROOT);
  String digits=query.replaceAll("[^0-9]","");
  List<AdminTaxDocumentListItem> matches=documents.findAll(spec,newest).stream().map(this::adminItem)
   .filter(item->matchesParty(item.supplier(),query,digits)||matchesParty(item.recipient(),query,digits)).toList();
  int from=(int)Math.min((long)page*size,matches.size());int to=Math.min(from+size,matches.size());
  return new PageImpl<>(matches.subList(from,to),pageable,matches.size());
 }
 private boolean matchesParty(AdminTaxDocumentListItem.Party party,String query,String digits){
  return party.name()!=null && party.name().toLowerCase(Locale.ROOT).contains(query)
   || !digits.isEmpty() && party.businessRegistrationNumber()!=null && party.businessRegistrationNumber().contains(digits);
 }
 private AdminTaxDocumentListItem adminItem(InternalTaxDocument d){
  var v=view(d);return new AdminTaxDocumentListItem(v.id(),v.payment_id(),v.kind(),v.state(),v.supplier(),v.recipient(),
   v.supply(),v.vat(),v.total(),v.write_date(),v.legally_issued(),v.nts_state(),v.canonical_operation_state(),v.issuance_executable());
 }
 private View view(InternalTaxDocument d){
  var result=executions.findByDocumentId(d.getId());var run=result.map(execution::compatibilityView);
  boolean issued=run.map(InternalTaxExecutionPersistenceService.View::legally_issued).orElse(false);
  boolean executable=d.getState()==InternalTaxDocument.State.APPROVED && result.map(e->!e.isDispatched()).orElse(true) && execution.policyAllows(d,false);
  var nts=run.map(v->FinancialGateway.NtsState.valueOf(v.nts_state().name())).orElse(FinancialGateway.NtsState.NOT_SENT);
  var invoice=d.getFinancialInvoiceId()==null?Optional.<FinancialTaxInvoice>empty():invoices.findById(d.getFinancialInvoiceId());
  return new View(d.getId(),d.getPaymentId(),d.getOriginalDocumentId(),d.getKind(),d.getState(),d.getSupply(),d.getVat(),d.getTotal(),d.getVersion(),issued,executable,nts,
   items.findByDocumentIdOrderByLineNumber(d.getId()).stream().map(i->new ItemView(i.getLineNumber(),i.getItemCode(),i.getSupply(),i.getVat())).toList(),execution.current(d,false),d.getRevisionOfId(),d.isSuperseded(),
   run.map(InternalTaxExecutionPersistenceService.View::financial_operation_id).orElse(null),run.map(InternalTaxExecutionPersistenceService.View::canonical_state).orElse("NOT_PREPARED"),
   d.getWriteDate(),partyView(d.getSupplierSnapshotId()),partyView(d.getRecipientSnapshotId()),d.getTaxation(),d.getModification(),
   d.getFinancialInvoiceId(),invoice.map(FinancialTaxInvoice::getExternalId).orElse(null),run.map(InternalTaxExecutionPersistenceService.View::failure_code).orElse(null));
 }
 private AdminTaxDocumentListItem.Party partyView(Long id){
  var party=parties.findById(id).orElseThrow(this::missing);
  try{
   String context="party:"+party.getRole()+":"+party.getSubjectUserId()+":"+party.getCreatedBy();
   JsonNode details=mapper.readTree(vault.open(context,party.getEncryptedDetails()));
   String representative=details.path("representativeName").asText(null);
   if(representative==null)representative=details.path("representative_name").asText(null);
   return new AdminTaxDocumentListItem.Party(party.getRole().name(),details.path("brn").asText(null),
    details.path("name").asText(null),representative,details.path("email").asText(null));
  }catch(Exception ex){throw new CustomException(ErrorCode.PAYMENT_FINANCIAL_POLICY_UNCONFIRMED);}
 }
 private void readRole(Long user){if(user==null || !"ADMIN".equals(sources.userType(user,false).orElse("")))throw new CustomException(ErrorCode.FORBIDDEN);}
 private void role(Long user){if(user==null || !"ADMIN".equals(sources.userType(user,true).orElse("")))throw new CustomException(ErrorCode.FORBIDDEN);}
 private CustomException missing(){return new CustomException(ErrorCode.NOT_FOUND);}
 private CustomException invalid(){return new CustomException(ErrorCode.INVALID_INPUT);}
 private CustomException conflict(){return new CustomException(ErrorCode.PAYMENT_EXECUTION_CONFLICT);}
}
