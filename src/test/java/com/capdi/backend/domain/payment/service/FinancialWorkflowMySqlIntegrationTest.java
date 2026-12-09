package com.capdi.backend.domain.payment.service;

import com.capdi.backend.domain.announcement.entity.*;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.bid.entity.*;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.client.repository.ClientRepository;
import com.capdi.backend.domain.expert.client.*;
import com.capdi.backend.domain.expert.entity.*;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.domain.expert.repository.ExpertFileRepository;
import com.capdi.backend.domain.expert.repository.BusinessRegistrationInfoRepository;
import com.capdi.backend.domain.payment.dto.*;
import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.gateway.*;
import com.capdi.backend.domain.payment.repository.*;
import com.capdi.backend.domain.user.entity.*;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.*;
import com.capdi.backend.global.jwt.JwtUtil;
import com.fasterxml.jackson.databind.*;
import jakarta.persistence.EntityManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;
import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("mysql-integration") @Testcontainers
@Import(FinancialWorkflowMySqlIntegrationTest.FakeConfig.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.config.location=classpath:/application.yml","spring.profiles.active=issue57-processing-test",
        "server.address=127.0.0.1","spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
        "spring.flyway.enabled=true","spring.flyway.baseline-on-migrate=false","spring.flyway.validate-on-migrate=true",
        "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.show-sql=false","logging.level.org.hibernate.SQL=OFF",
        "nts.business.enabled=false","subscription.billing-key-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
class FinancialWorkflowMySqlIntegrationTest {
 @Autowired FakePayoutProvider fakePayout;
 @Autowired FakeTaxInvoiceProvider fakeTax;
 static final java.util.concurrent.atomic.AtomicBoolean taxAuthorized=new java.util.concurrent.atomic.AtomicBoolean();
 @Autowired InternalTaxExecutionPersistenceService taxPersistence;@Autowired InternalTaxExecutionService taxExecution;@Autowired InternalPayoutService internalPayouts;
    @TestConfiguration static class FakeConfig {
        @Bean @Primary FakeTaxInvoiceProvider fakeTax(){return new FakeTaxInvoiceProvider();}
        @Bean @Primary com.capdi.backend.domain.payment.config.TaxExecutionAuthorization taxAuthorization(){return taxAuthorized::get;}
        @Bean @Primary FakePayoutProvider fakePayout(){return new FakePayoutProvider();}
        @Bean @Primary FakePaymentGateway fakeGateway(){return new FakePaymentGateway();}
        @Bean @Primary FakeFinancialGateway fakeFinancialGateway(){return new FakeFinancialGateway();}
        @Bean @Primary FakeSubscriptionPgClient fakeSubscriptionPgClient(){return new FakeSubscriptionPgClient();}
        @Bean @Primary com.capdi.backend.domain.payment.config.FinancialPolicy reviewedPolicy(){
            return new com.capdi.backend.domain.payment.config.FinancialPolicy(EnumSet.allOf(FinancialGateway.Kind.class),
                "SYNTHETIC_REVIEWED_V1",true,Set.of("1234567891"),"contract-synthetic");
        }
        @Bean @Primary FinancialVault syntheticVault(){return new FinancialVault("test",Map.of("test",new byte[32]));}

    }
    static MutableClock testPaymentClock(){return new MutableClock();}
    static class MutableClock extends Clock {
        final AtomicReference<Instant> now=new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        void reset(){now.set(Instant.parse("2026-01-01T00:00:00Z"));}
        void advance(long seconds){now.updateAndGet(i->i.plusSeconds(seconds));}
        public Instant instant(){return now.get();}
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}
    }
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("capdi_issue57_financial_test").withUsername("processing57_test")
            .withPassword(UUID.randomUUID().toString()).withTmpFs(Map.of("/var/lib/mysql","rw"))
            .withLabel("capdi.test.scope","issue57-financial-ephemeral");
    @TempDir static Path uploads;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",MYSQL::getJdbcUrl);registry.add("spring.datasource.username",MYSQL::getUsername);
        registry.add("spring.datasource.password",MYSQL::getPassword);registry.add("file.storage.upload-dir",()->uploads.toString());
        registry.add("jwt.secret",()->UUID.randomUUID()+"-isolated-processing-test");
    }
    @Autowired TestRestTemplate http;@Autowired ObjectMapper mapper;@Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;@Autowired Flyway flyway;@Autowired UserRepository users;
    @Autowired ClientRepository clients;@Autowired ExpertProfileRepository profiles;
    @Autowired AnnouncementRepository announcements;@Autowired BidRepository bids;
    @MockitoSpyBean PaymentRepository payments;
    @Autowired PaymentAttemptRepository attempts;@Autowired PaymentReconciliationJobRepository jobs;
    @Autowired PaymentWebhookEventRepository events;@Autowired PaymentExecutionService execution;
    @Autowired PaymentExecutionPersistenceService persistence;@Autowired PaymentWebhookService webhooks;
    @Autowired PaymentReconciliationService recovery;@Autowired PlatformTransactionManager manager;
    @Autowired EntityManager em;@Autowired JwtUtil jwt;@Autowired FakePaymentGateway fake;@org.springframework.test.context.bean.override.convention.TestBean(name="paymentClock",methodName="testPaymentClock",enforceOverride=true) Clock clock;
    @Autowired @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping;
    @MockitoBean GoogleVisionOcrClient vision;@MockitoBean NtsHttpTransport nts;
    @LocalServerPort int port;
    @Test void adminSettlementQueueFiltersBeforePaginationAndClosesOnlyAfterFullPayment() throws Exception {
        var f=order(PaymentMethod.CARD);long attempt=ready(f);assertThat(confirm(f,attempt,"queue-payment").status()).isEqualTo(200);
        long admin=newAdmin();
        long announcement=jdbc.queryForObject("SELECT announcement_id FROM payments WHERE id=?",Long.class,f.payment());
        jdbc.update("UPDATE announcement SET progress_step='STEP_6_RECEIVED' WHERE id=?",announcement);
        assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/settlements",null,null).status()).isEqualTo(200);
        long account=id(send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/settlement-accounts",
            Map.of("bank","KB","number","000000123456","holder","Synthetic Person","contactName","Synthetic Person","contactEmail","synthetic@example.test","contactPhone","01000000000"),null));
        String detailPath="/admin/settlement-queue/"+f.payment();
        var detail=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,detailPath,null,null);
        assertThat(detail.status()).as(detail.body()).isEqualTo(200);
        assertThat(detail.data().path("account").path("id").asLong()).isEqualTo(account);
        assertThat(detail.data().path("account").path("masked_number").asText()).isEqualTo("****3456");
        assertThat(detail.body()).doesNotContain("000000123456","encrypted_details");
        assertThat(detail.data().path("blockers").toString()).contains("계좌 및 예금주");
        assertThat(send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.GET,detailPath,null,null).status()).isEqualTo(403);
        assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue?status=INVALID",null,null).status()).isEqualTo(400);
        var pending=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue?status=PENDING&size=1",null,null);
        assertThat(pending.status()).as(pending.body()).isEqualTo(200);
        assertThat(pending.data().path("items").get(0).path("payment_id").asLong()).isEqualTo(f.payment());
        new TransactionTemplate(manager).executeWithoutResult(tx->{var b=balancesFinance.findByPaymentId(f.payment()).orElseThrow();b.reserve(new BigDecimal("900"));balancesFinance.flush();});
        assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,detailPath,null,null).data().path("request").path("state").asText()).isEqualTo("PROCESSING");
        var completeBefore=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue?status=COMPLETED&size=1",null,null).data().path("total").asLong();
        new TransactionTemplate(manager).executeWithoutResult(tx->{var b=balancesFinance.findByPaymentId(f.payment()).orElseThrow();b.paid(new BigDecimal("900"));balancesFinance.flush();});
        var completed=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue?status=COMPLETED&size=1",null,null);
        assertThat(completed.status()).as(completed.body()).isEqualTo(200);
        assertThat(completed.data().path("total").asLong()).isEqualTo(completeBefore+1);
        assertThat(completed.data().path("items").get(0).path("state").asText()).isEqualTo("COMPLETED");
        assertThat(completed.data().path("items").get(0).path("payment_id").asLong()).isEqualTo(f.payment());
        new TransactionTemplate(manager).executeWithoutResult(tx->{var b=balancesFinance.findByPaymentId(f.payment()).orElseThrow();b.refund(new BigDecimal("100"));balancesFinance.flush();});
        assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,detailPath,null,null).data().path("request").path("state").asText()).isEqualTo("ON_HOLD");
        assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue?status=COMPLETED&size=1",null,null).data().path("total").asLong()).isEqualTo(completeBefore);
        jdbc.update("UPDATE announcement SET progress_step='STEP_7_COMPLETED' WHERE id=?",announcement);
        assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,detailPath,null,null).status()).isEqualTo(200);
        jdbc.update("UPDATE announcement SET progress_step='STEP_5_SERVICE_PERFORMED' WHERE id=?",announcement);
        assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,detailPath,null,null).status()).isEqualTo(404);
    }

    record SimulationFixture(Fixture order,long admin,long account,JsonNode detail) {}
    SimulationFixture simulationFixture(boolean register) throws Exception {return simulationFixture(register,"1000");}
    SimulationFixture simulationFixture(boolean register,String amount) throws Exception {
        var f=order(PaymentMethod.CARD,amount);long attempt=ready(f);assertThat(confirm(f,attempt,"simulation-payment").status()).isEqualTo(200);
        long admin=newAdmin();long announcement=jdbc.queryForObject("SELECT announcement_id FROM payments WHERE id=?",Long.class,f.payment());
        jdbc.update("UPDATE announcement SET progress_step='STEP_6_RECEIVED' WHERE id=?",announcement);
        assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/settlements",null,null).status()).isEqualTo(200);
        long account=register?id(send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/settlement-accounts",
            Map.of("bank","KB","number","000000123456","holder","Synthetic Person","contactName","Synthetic Person","contactEmail","synthetic@example.test","contactPhone","01000000000"),null)):0;
        var detail=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue/"+f.payment(),null,null);
        assertThat(detail.status()).as(detail.body()).isEqualTo(200);
        return new SimulationFixture(f,admin,account,detail.data());
    }
    Map<String,Object> simulationBody(SimulationFixture f){return Map.of("expected_balance_version",f.detail().path("balance_version").asLong(),"account_id",f.account(),"expected_account_revision",1,"amount",900);}
    @Test void sandboxSettlementCompletesWithoutProviderOrBankProofAndConcurrentRetriesAreIdempotent() throws Exception {
        var f=simulationFixture(true);String path="/admin/settlement-queue/"+f.order().payment()+"/simulations";
        assertThat(f.detail().path("simulation_available").asBoolean()).isTrue();
        assertThat(f.detail().path("account").path("state").asText()).isEqualTo("UNVERIFIED");
        assertThat(send(f.order().expert(),UserTypeEnum.EXPERT,HttpMethod.POST,path,simulationBody(f),null).status()).isEqualTo(403);
        var pool=Executors.newFixedThreadPool(2);
        Reply first,second;
        try {
            var one=pool.submit(()->send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,simulationBody(f),null));
            var two=pool.submit(()->send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,simulationBody(f),null));
            first=one.get(30,TimeUnit.SECONDS);second=two.get(30,TimeUnit.SECONDS);
        }finally{pool.shutdownNow();}
        long operation=id(first);assertThat(id(second)).isEqualTo(operation);
        assertThat(first.data().path("simulated").asBoolean()).isTrue();
        assertThat(first.data().path("type").asText()).isEqualTo("SIMULATED_PAYOUT");
        assertThat(first.data().path("provider_environment").asText()).isEqualTo("SIMULATION");
        assertThat(first.data().path("state").asText()).isEqualTo("SUCCEEDED");
        assertThat(finance.submits).hasValue(0);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE payment_id=? AND kind='PAYOUT'",Integer.class,f.order().payment())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT paid FROM settlement_balances WHERE payment_id=?",BigDecimal.class,f.order().payment())).isEqualByComparingTo("900");
        assertThat(jdbc.queryForObject("SELECT reserved FROM settlement_balances WHERE payment_id=?",BigDecimal.class,f.order().payment())).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT state FROM expert_settlement_accounts WHERE id=?",String.class,f.account())).isEqualTo("UNVERIFIED");
        assertThat(jdbc.queryForObject("SELECT kyc_verified FROM expert_settlement_accounts WHERE id=?",Boolean.class,f.account())).isFalse();
        assertThat(jdbc.queryForObject("SELECT actor_id FROM financial_operation_audits WHERE operation_id=? AND action='SANDBOX_SIMULATED'",Long.class,operation)).isEqualTo(f.admin());
        assertThat(jdbc.query("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? GROUP BY movement_key",(rs,n)->rs.getBigDecimal(1),f.order().payment())).allMatch(amount->amount.signum()==0);
        assertThat(execute(f.admin(),operation).status()).isEqualTo(409);assertThat(finance.submits).hasValue(0);
        var detail=send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue/"+f.order().payment(),null,null).data();
        assertThat(detail.path("request").path("state").asText()).isEqualTo("COMPLETED");
        assertThat(detail.path("request").path("simulated").asBoolean()).isTrue();
        assertThat(detail.path("simulation_available").asBoolean()).isFalse();
        String code=detail.path("request").path("announcement_code").asText();
        var context=send(f.order().client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/announcements/"+code+"/payment-context",null,null);
        assertThat(context.status()).as(context.body()).isEqualTo(200);
        assertThat(context.data().path("settlement").path("state").asText()).isEqualTo("PAID");
        assertThat(context.data().path("settlement").path("simulated").asBoolean()).isTrue();
        assertThat(send(f.order().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlements/"+f.order().payment(),null,null).data().path("simulated").asBoolean()).isTrue();
    }
    @ParameterizedTest @ValueSource(strings={"PRODUCTION","DISABLED"})
    void sandboxSettlementRejectsNonTestPayments(String environment) throws Exception {
        var f=simulationFixture(true);
        jdbc.update("UPDATE payment_attempts SET environment=?,provider_transaction_id=CASE WHEN ?='DISABLED' THEN NULL ELSE provider_transaction_id END WHERE payment_id=?",environment,environment,f.order().payment());
        String path="/admin/settlement-queue/"+f.order().payment();
        assertThat(send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,path,null,null).data().path("simulation_available").asBoolean()).isFalse();
        assertThat(send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/simulations",simulationBody(f),null).status()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT paid FROM settlement_balances WHERE payment_id=?",BigDecimal.class,f.order().payment())).isEqualByComparingTo("0");
        assertThat(finance.submits).hasValue(0);
    }
    @Test void sandboxSettlementRejectsStaleSnapshotsAmountsMissingAccountsAndHeldBalances() throws Exception {
        var missing=simulationFixture(false);
        assertThat(missing.detail().path("simulation_available").asBoolean()).isFalse();
        var f=simulationFixture(true);String path="/admin/settlement-queue/"+f.order().payment()+"/simulations";
        for(var field:List.of("expected_balance_version","expected_account_revision","amount")){
            var body=new HashMap<>(simulationBody(f));body.put(field,field.equals("amount")?899:99);
            assertThat(send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,body,null).status()).isEqualTo(409);
        }
        new TransactionTemplate(manager).executeWithoutResult(tx->{var b=balancesFinance.findByPaymentId(f.order().payment()).orElseThrow();b.hold();balancesFinance.flush();});
        assertThat(send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,simulationBody(f),null).status()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE payment_id=? AND kind='PAYOUT'",Integer.class,f.order().payment())).isZero();
        assertThat(finance.submits).hasValue(0);
    }

    @Test void wholeWonSettlementIsReadyBeforeSandboxPayout() throws Exception {
        var f=simulationFixture(true,"151515");String path="/admin/settlement-queue/"+f.order().payment();
        assertThat(f.detail().path("request").path("state").asText()).isEqualTo("PENDING");
        assertThat(f.detail().path("simulation_supported").asBoolean()).isTrue();
        assertThat(f.detail().path("simulation_available").asBoolean()).isTrue();
        assertThat(f.detail().path("simulation_platform_amount").decimalValue()).isEqualByComparingTo("15151");
        assertThat(f.detail().path("simulation_amount").decimalValue()).isEqualByComparingTo("136364");
        assertThat(jdbc.queryForObject("SELECT simulation_rounding FROM settlement_balances WHERE payment_id=?",Boolean.class,f.order().payment())).isFalse();
        var body=new HashMap<>(simulationBody(f));body.put("amount",136364);
        var result=send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/simulations",body,null);long operation=id(result);
        assertThat(result.data().path("amount").decimalValue()).isEqualByComparingTo("136364");
        assertThat(jdbc.queryForObject("SELECT simulation_rounding FROM settlement_balances WHERE payment_id=?",Boolean.class,f.order().payment())).isTrue();
        var detail=send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,path,null,null).data();
        assertThat(detail.path("request").path("state").asText()).isEqualTo("COMPLETED");
        assertThat(detail.path("request").path("platform_amount").decimalValue()).isEqualByComparingTo("15151");
        assertThat(detail.path("request").path("expert_amount").decimalValue()).isEqualByComparingTo("136364");
        assertThat(detail.path("request").path("remaining").decimalValue()).isEqualByComparingTo("0");
        assertThat(detail.path("request").path("simulated").asBoolean()).isTrue();
        var completed=send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue?status=COMPLETED&page=0&size=100",null,null);
        assertThat(completed.status()).isEqualTo(200);
        assertThat(completed.data().path("items")).anyMatch(row->row.path("payment_id").asLong()==f.order().payment());
        assertThat(jdbc.queryForObject("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? AND bucket='EXPERT_PAYABLE'",BigDecimal.class,f.order().payment())).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? AND bucket='PLATFORM_FEE'",BigDecimal.class,f.order().payment())).isEqualByComparingTo("15151");
        assertThat(jdbc.query("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? GROUP BY movement_key",(rs,n)->rs.getBigDecimal(1),f.order().payment())).allMatch(amount->amount.signum()==0);
        assertThat(finance.submits).hasValue(0);
        assertThat(id(send(f.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/simulations",body,null))).isEqualTo(operation);
    }

    record GuestOrder(String phone,String code,long bid,long clientInfo,long expert){}
    GuestOrder guestPaymentFixture(String phone){
        return new TransactionTemplate(manager).execute(tx->{
            var info=clients.saveAndFlush(ClientInfo.builder().representativeName("Synthetic Guest").contact(phone)
                .email("guest@example.test").companyName("Guest Company").businessNumber("1234567891").address("Synthetic Address").build());
            var expert=users.saveAndFlush(User.builder().userType(UserTypeEnum.EXPERT).name("Synthetic Guest Expert").email(UUID.randomUUID()+"@example.test").phone("01000000000").build());
            profiles.saveAndFlush(ExpertProfile.createDefault(expert,"Synthetic Expert"));
            var a=announcements.saveAndFlush(Announcement.builder().clientInfo(info).announcementCode("GUEST-"+UUID.randomUUID())
                .industry(IndustryTypeEnum.CONSTRUCTION).purpose(AnnouncementPurposeEnum.REQUIRED_LICENSE).jobType(JobTypeEnum.LICENSE)
                .businessOwnerType(BusinessOwnerTypeEnum.CORPORATION).capital(new BigDecimal("1000000"))
                .status(AnnouncementStatusEnum.CLOSED).progressStep(AnnouncementProgressStepEnum.STEP_3_EXPERT_SELECTION).selectionRound(1).build());
            var bid=Bid.create(a,expert,new BigDecimal("1000"));bid.select(new BigDecimal("1000"));bids.saveAndFlush(bid);
            return new GuestOrder(phone,a.getAnnouncementCode(),bid.getId(),info.getId(),expert.getId());
        });
    }
    Reply guestPaymentRequest(String token,HttpMethod method,String route,Object body,String key)throws Exception{
        var headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);
        if(token!=null)headers.set("X-Phone-Token",token);if(key!=null)headers.set("Idempotency-Key",key);
        var r=http.exchange("http://127.0.0.1:"+port+"/api"+route,method,new HttpEntity<>(body,headers),String.class);
        return new Reply(r.getStatusCode().value(),mapper.readTree(r.getBody()).path("data"),r.getBody());
    }
    Reply guestCapabilityRequest(String token,HttpMethod method,String route,Object body,String key)throws Exception{
        var headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);
        if(token!=null)headers.set("X-Guest-Payment-Token",token);if(key!=null)headers.set("Idempotency-Key",key);
        var r=http.exchange("http://127.0.0.1:"+port+"/api"+route,method,new HttpEntity<>(body,headers),String.class);
        return new Reply(r.getStatusCode().value(),mapper.readTree(r.getBody()).path("data"),r.getBody());
    }
    Map<String,Object> guestPaymentBody(GuestOrder g){return Map.of("bid_id",g.bid(),"method","CARD");}
    long createGuestPayment(GuestOrder g)throws Exception{
        var r=guestPaymentRequest(jwt.generatePhoneToken(g.phone()),HttpMethod.POST,"/guest/announcements/"+g.code()+"/payments",guestPaymentBody(g),"guest-order");
        assertThat(r.status()).as(r.body()).isEqualTo(201);return r.data().path("payment_id").asLong();
    }
    @Test void guestPaymentCanCreatePrepareConfirmAndReadAfterPhoneReauthenticationWithoutMemberAccount()throws Exception{
        var g=guestPaymentFixture("01090000001");long userCount=users.count();String token=jwt.generatePhoneToken(g.phone());
        long payment=createGuestPayment(g);String base="/guest/payments/"+payment;
        var replay=guestPaymentRequest(token,HttpMethod.POST,"/guest/announcements/"+g.code()+"/payments",guestPaymentBody(g),"guest-order");
        assertThat(replay.status()).isEqualTo(200);assertThat(replay.data().path("payment_id").asLong()).isEqualTo(payment);
        assertThat(jdbc.queryForObject("SELECT client_user_id FROM payments WHERE id=?",Long.class,payment)).isNull();
        assertThat(jdbc.queryForObject("SELECT guest_client_info_id FROM payments WHERE id=?",Long.class,payment)).isEqualTo(g.clientInfo());
        var prepared=guestPaymentRequest(token,HttpMethod.POST,base+"/attempts",Map.of("method","CARD"),"guest-attempt");
        assertThat(prepared.status()).as(prepared.body()).isEqualTo(200);long attempt=prepared.data().path("attempt_id").asLong();
        assertThat(guestPaymentRequest(token,HttpMethod.POST,base+"/attempts",Map.of("method","CARD"),"guest-attempt").data().path("attempt_id").asLong()).isEqualTo(attempt);
        var context=guestPaymentRequest(token,HttpMethod.GET,"/guest/announcements/"+g.code()+"/payment-context",null,null);
        assertThat(context.status()).as(context.body()).isEqualTo(200);String pg=context.data().path("pg_payment_id").asText();
        assertThat(pg).startsWith("capdi_");
        var confirmed=guestPaymentRequest(token,HttpMethod.POST,base+"/attempts/"+attempt+"/confirmations",Map.of("confirmation_reference",pg),null);
        assertThat(confirmed.status()).as(confirmed.body()).isEqualTo(200);assertThat(confirmed.data().path("payment_status").asText()).isEqualTo("PAID");
        assertThat(guestPaymentRequest(token,HttpMethod.POST,base+"/attempts/"+attempt+"/confirmations",Map.of("confirmation_reference",pg),null).status()).isEqualTo(200);
        assertThat(fake.prepares).hasValue(1);assertThat(fake.confirms).hasValue(1);
        assertThat(jdbc.queryForObject("SELECT progress_step FROM announcement WHERE announcement_code=?",String.class,g.code())).isEqualTo("STEP_4_DIAGNOSIS_STARTED");
        String renewed=jwt.generatePhoneToken(g.phone());
        assertThat(guestPaymentRequest(renewed,HttpMethod.GET,"/guest/announcements/"+g.code()+"/payment-context",null,null).data().path("payment").path("status").asText()).isEqualTo("PAID");
        assertThat(send(g.expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/announcements/"+g.code()+"/payment-context",null,null).status()).isEqualTo(200);
        assertThat(users.count()).isEqualTo(userCount);
    }
    @Test void scopedGuestCapabilitiesSeparateReadOrderAndAttemptAndBindAnnouncement()throws Exception{
        var g=guestPaymentFixture("01090000121");String phone=jwt.generatePhoneToken(g.phone());
        String root="/announcements/guest/"+g.code()+"/payment";
        var orderCapability=guestPaymentRequest(phone,HttpMethod.POST,root+"/order-capability",null,null);
        var readCapability=guestPaymentRequest(phone,HttpMethod.POST,root+"/read-capability",null,null);
        var attemptCapability=guestPaymentRequest(phone,HttpMethod.POST,root+"/attempt-capability",null,null);
        assertThat(orderCapability.status()).isEqualTo(200);assertThat(orderCapability.data().path("scope").asText()).isEqualTo("PAYMENT_ORDER_CREATE");
        assertThat(readCapability.data().path("scope").asText()).isEqualTo("PAYMENT_STATUS_READ");
        assertThat(attemptCapability.data().path("scope").asText()).isEqualTo("PAYMENT_ATTEMPT_EXECUTE");
        String orderToken=orderCapability.data().path("accessToken").asText();
        String readToken=readCapability.data().path("accessToken").asText();
        String attemptToken=attemptCapability.data().path("accessToken").asText();
        String orders=root+"/orders";
        assertThat(guestCapabilityRequest(readToken,HttpMethod.POST,orders,guestPaymentBody(g),"scoped-order").status()).isEqualTo(401);
        var created=guestCapabilityRequest(orderToken,HttpMethod.POST,orders,guestPaymentBody(g),"scoped-order");
        assertThat(created.status()).as(created.body()).isEqualTo(201);long payment=created.data().path("payment_id").asLong();
        assertThat(guestCapabilityRequest(attemptToken,HttpMethod.POST,orders,guestPaymentBody(g),"wrong-scope").status()).isEqualTo(401);
        assertThat(guestCapabilityRequest(readToken,HttpMethod.GET,orders+"/"+payment,null,null).status()).isEqualTo(200);
        assertThat(guestCapabilityRequest(readToken,HttpMethod.GET,"/announcements/guest/OTHER/payment/orders/"+payment,null,null).status()).isEqualTo(404);
        var prepared=guestCapabilityRequest(attemptToken,HttpMethod.POST,orders+"/"+payment+"/attempts",Map.of("method","CARD"),"scoped-attempt");
        assertThat(prepared.status()).as(prepared.body()).isEqualTo(200);long attempt=prepared.data().path("attempt_id").asLong();
        assertThat(guestCapabilityRequest(readToken,HttpMethod.GET,orders+"/"+payment+"/attempts/"+attempt,null,null).status()).isEqualTo(401);
        assertThat(guestCapabilityRequest(attemptToken,HttpMethod.GET,orders+"/"+payment+"/attempts/"+attempt,null,null).status()).isEqualTo(200);
    }
    @Test void guestPaymentRejectsWrongPhoneMemberTokenExpiredTokenAndOtherPaymentIds()throws Exception{
        var g=guestPaymentFixture("01090000002");long payment=createGuestPayment(g);String base="/guest/payments/"+payment;
        String wrong=jwt.generatePhoneToken("01090000003");
        assertThat(guestPaymentRequest(wrong,HttpMethod.GET,base,null,null).status()).isEqualTo(403);
        assertThat(guestPaymentRequest(wrong,HttpMethod.POST,base+"/attempts",Map.of("method","CARD"),"wrong-attempt").status()).isEqualTo(403);
        assertThat(guestPaymentRequest(wrong,HttpMethod.GET,base+"/attempts/999/checkout",null,null).status()).isEqualTo(403);
        assertThat(guestPaymentRequest(wrong,HttpMethod.POST,base+"/attempts/999/confirmations",Map.of("confirmation_reference","wrong"),null).status()).isEqualTo(403);
        assertThat(guestPaymentRequest(wrong,HttpMethod.POST,base+"/attempts/999/reconciliations",null,null).status()).isEqualTo(403);
        assertThat(guestPaymentRequest(null,HttpMethod.GET,base,null,null).status()).isEqualTo(401);
        assertThat(guestPaymentRequest(jwt.generateToken(g.expert(),UserTypeEnum.EXPERT),HttpMethod.GET,base,null,null).status()).isEqualTo(401);
        var key=(javax.crypto.SecretKey)org.springframework.test.util.ReflectionTestUtils.getField(jwt,"phoneKey");
        String expired=io.jsonwebtoken.Jwts.builder().subject(g.phone()).claim("typ","PHONE").expiration(new java.util.Date(1)).signWith(key).compact();
        assertThat(guestPaymentRequest(expired,HttpMethod.GET,base,null,null).status()).isEqualTo(401);
        var member=order(PaymentMethod.CARD);
        assertThat(send(member.client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/payments/"+payment,null,null).status()).isEqualTo(403);
        assertThat(guestPaymentRequest(jwt.generatePhoneToken("01000000000"),HttpMethod.GET,"/guest/payments/"+member.payment(),null,null).status()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE payment_id=?",Integer.class,payment)).isZero();
    }
    @Test void guestPaymentConcurrentOrdersShareOnePaymentAndConflictingIdempotencyKeyIsRejected()throws Exception{
        var g=guestPaymentFixture("01090000004");String token=jwt.generatePhoneToken(g.phone());String route="/guest/announcements/"+g.code()+"/payments";
        var pool=Executors.newFixedThreadPool(2);Reply a,b;
        try{var one=pool.submit(()->guestPaymentRequest(token,HttpMethod.POST,route,guestPaymentBody(g),"concurrent-guest"));var two=pool.submit(()->guestPaymentRequest(token,HttpMethod.POST,route,guestPaymentBody(g),"concurrent-guest"));a=one.get(30,TimeUnit.SECONDS);b=two.get(30,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
        assertThat(a.status()).as(a.body()).isIn(200,201);assertThat(b.status()).as(b.body()).isIn(200,201);
        assertThat(a.data().path("payment_id").asLong()).isEqualTo(b.data().path("payment_id").asLong());
        assertThat(guestPaymentRequest(token,HttpMethod.POST,route,Map.of("bid_id",g.bid()+999,"method","CARD"),"concurrent-guest").status()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE guest_client_info_id=?",Integer.class,g.clientInfo())).isEqualTo(1);
    }
    @Test void guestPaymentWorkerAndWebhookRecoverWithoutPhoneSessionOrDuplicateCharge()throws Exception{
        var g=guestPaymentFixture("01090000005");String token=jwt.generatePhoneToken(g.phone());long payment=createGuestPayment(g);
        long attempt=guestPaymentRequest(token,HttpMethod.POST,"/guest/payments/"+payment+"/attempts",Map.of("method","CARD"),"worker-attempt").data().path("attempt_id").asLong();
        fake.confirmFunction=r->{throw new PaymentGateway.GatewayException(PaymentProcessingFailure.TIMEOUT);};
        var uncertain=guestPaymentRequest(token,HttpMethod.POST,"/guest/payments/"+payment+"/attempts/"+attempt+"/confirmations",Map.of("confirmation_reference","synthetic-guest"),null);
        assertThat(uncertain.status()).as(uncertain.body()).isEqualTo(200);assertThat(uncertain.data().path("payment_status").asText()).isEqualTo("UNKNOWN");
        fake.fetchFunction=r->fake.publish(r,PaymentGateway.State.PAID);
        assertThat(execution.reconcileInternal(attempt).getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(fake.confirms).hasValue(1);assertThat(fake.fetches).hasValue(1);
        var other=guestPaymentFixture("01090000006");long second=createGuestPayment(other);
        long secondAttempt=guestPaymentRequest(jwt.generatePhoneToken(other.phone()),HttpMethod.POST,"/guest/payments/"+second+"/attempts",Map.of("method","CARD"),"webhook-attempt").data().path("attempt_id").asLong();
        var run=persistence.locate(secondAttempt);
        byte[] payload=("guest-event|"+run.reference().attemptKey()+"|"+run.reference().orderId()).getBytes(StandardCharsets.UTF_8);
        var receipt=webhooks.receive(Map.of("X-Test-Signature",List.of("SYNTHETIC_SIGNATURE")),payload);
        webhooks.process(receipt.id());
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE id=?",String.class,second)).isEqualTo("PAID");
        assertThat(webhooks.receive(Map.of("X-Test-Signature",List.of("SYNTHETIC_SIGNATURE")),payload).duplicate()).isTrue();
        assertThat(fake.confirms).hasValue(1);
    }
    @Test void guestPaymentChangePreservesMemberPaymentFlow()throws Exception{
        var f=order(PaymentMethod.CARD);long attempt=ready(f);assertThat(confirm(f,attempt,"member-regression").status()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT guest_client_info_id FROM payments WHERE id=?",Long.class,f.payment())).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE id=?",String.class,f.payment())).isEqualTo("PAID");
    }

    long addressOptionalExpert(){return new TransactionTemplate(manager).execute(tx->{
        var user=users.saveAndFlush(User.builder().userType(UserTypeEnum.EXPERT).name("Address Optional Expert").email(UUID.randomUUID()+"@example.test").phone("01000000000").build());
        var profile=ExpertProfile.createDefault(user,"Address Optional Office");profile.updateVerificationStatus(VerificationStatusEnum.APPROVED,null);profiles.saveAndFlush(profile);return user.getId();
    });}
    Map<String,Object> addressOptionalCompany(){return new HashMap<>(Map.of("representativeName","Synthetic Client","contact","010-9000-0011","email","client@example.test","companyName","Address Optional Company","businessNumber","123-45-67891"));}
    Map<String,Object> addressOptionalAnnouncement(){return Map.of("industry","CONSTRUCTION","purpose","ETC","businessOwnerType","CORPORATION","capital",1000000,"capitalScale",1000,"diagnosisReason","CAPITAL_CHANGE");}
    @Test void addressOptionalGuestCanReceiveBidsUpdateCompanyCloseAndSelectExpert()throws Exception{
        String token=jwt.generatePhoneToken("01090000011");var company=addressOptionalCompany();
        var created=guestPaymentRequest(token,HttpMethod.POST,"/announcements/guest",Map.of("clientInfo",company,"announcement",addressOptionalAnnouncement()),null);
        assertThat(created.status()).as(created.body()).isEqualTo(201);String code=created.data().path("announcement_code").asText();
        assertThat(jdbc.queryForObject("SELECT progress_step FROM announcement WHERE announcement_code=?",String.class,code)).isEqualTo("STEP_2_BID_CLOSED");
        long expert=addressOptionalExpert();var bid=send(expert,UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/job-posts/"+code+"/bids",Map.of("bid_amount",1000),null);
        assertThat(bid.status()).as(bid.body()).isEqualTo(201);long bidId=jdbc.queryForObject("SELECT id FROM bids WHERE announcement_code=?",Long.class,code);
        company.put("address","");
        assertThat(guestPaymentRequest(token,HttpMethod.PUT,"/announcements/guest/"+code+"/client-info",company,null).status()).isEqualTo(200);
        var missingCompany=new HashMap<>(company);missingCompany.put("companyName","");
        assertThat(guestPaymentRequest(token,HttpMethod.PUT,"/announcements/guest/"+code+"/client-info",missingCompany,null).status()).isEqualTo(409);
        assertThat(guestPaymentRequest(token,HttpMethod.PATCH,"/announcements/guest/"+code+"/close",null,null).status()).isEqualTo(200);
        var selected=guestPaymentRequest(token,HttpMethod.PATCH,"/announcements/guest/"+code+"/bids/"+bidId+"/select",Map.of("final_amount",1000),null);
        assertThat(selected.status()).as(selected.body()).isEqualTo(200);
        var paidOrder=guestPaymentRequest(token,HttpMethod.POST,"/guest/announcements/"+code+"/payments",Map.of("bid_id",bidId,"method","CARD"),"address-optional-order");
        assertThat(paidOrder.status()).as(paidOrder.body()).isEqualTo(201);
    }
    @Test void addressOptionalMemberCanReceiveBidsAndClearAddressAfterBid()throws Exception{
        long client=users.saveAndFlush(User.builder().userType(UserTypeEnum.CLIENT).name("Address Optional Client").email(UUID.randomUUID()+"@example.test").phone("01090000011").build()).getId();
        var company=addressOptionalCompany();assertThat(send(client,UserTypeEnum.CLIENT,HttpMethod.POST,"/client-info",company,null).status()).isEqualTo(201);
        var created=send(client,UserTypeEnum.CLIENT,HttpMethod.POST,"/announcements",addressOptionalAnnouncement(),null);
        assertThat(created.status()).as(created.body()).isEqualTo(201);String code=created.data().path("announcement_code").asText();
        assertThat(jdbc.queryForObject("SELECT progress_step FROM announcement WHERE announcement_code=?",String.class,code)).isEqualTo("STEP_2_BID_CLOSED");
        long expert=addressOptionalExpert();assertThat(send(expert,UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/job-posts/"+code+"/bids",Map.of("bid_amount",1000),null).status()).isEqualTo(201);
        company.put("address","");assertThat(send(client,UserTypeEnum.CLIENT,HttpMethod.PUT,"/client-info",company,null).status()).isEqualTo(200);
        assertThat(send(client,UserTypeEnum.CLIENT,HttpMethod.PATCH,"/announcements/"+code+"/close",null,null).status()).isEqualTo(200);
    }
    @Test void addressOptionalMigrationRepairsExistingOpenRequestsOnly()throws Exception{
        var open=guestPaymentFixture("01090000012");var incomplete=guestPaymentFixture("01090000013");var selected=guestPaymentFixture("01090000014");
        jdbc.update("UPDATE announcement SET status='ACTIVE',progress_step='STEP_1_REGISTERED' WHERE announcement_code IN (?,?)",open.code(),incomplete.code());
        jdbc.update("UPDATE client_info SET address=NULL WHERE id=?",open.clientInfo());jdbc.update("UPDATE client_info SET company_name='' WHERE id=?",incomplete.clientInfo());
        try(var connection=dataSource.getConnection()){
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,new org.springframework.core.io.ClassPathResource("db/migration/V45__make_client_address_optional_for_bidding.sql"));
        }
        assertThat(jdbc.queryForObject("SELECT progress_step FROM announcement WHERE announcement_code=?",String.class,open.code())).isEqualTo("STEP_2_BID_CLOSED");
        assertThat(jdbc.queryForObject("SELECT progress_step FROM announcement WHERE announcement_code=?",String.class,incomplete.code())).isEqualTo("STEP_1_REGISTERED");
        assertThat(jdbc.queryForObject("SELECT progress_step FROM announcement WHERE announcement_code=?",String.class,selected.code())).isEqualTo("STEP_3_EXPERT_SELECTION");
        long expert=addressOptionalExpert();assertThat(send(expert,UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/job-posts/"+open.code()+"/bids",Map.of("bid_amount",1000),null).status()).isEqualTo(201);
    }

    record Fixture(long client,long expert,long payment) { }
    record Reply(int status,JsonNode data,String body) { }
    @BeforeEach void setup() throws Exception {
        fake.reset();finance.reset();fakePayout.reset();fakeTax.reset();fakeSubscription.reset();taxAuthorized.set(false);reset(financeOperations);((MutableClock)clock).reset();
        try(var c=dataSource.getConnection()) {
            assertThat(c.getCatalog()).isEqualTo("capdi_issue57_financial_test");
            assertThat(c.getMetaData().getURL()).startsWith(MYSQL.getJdbcUrl());
        }
    }
    @AfterEach void noOtherExternalApis(){verifyNoInteractions(vision,nts);}
    Fixture order(PaymentMethod method) throws Exception {return order(method,"1000");}
    Fixture order(PaymentMethod method,String amount) throws Exception {
        long[] values=new TransactionTemplate(manager).execute(tx->{
            User client=users.saveAndFlush(User.builder().userType(UserTypeEnum.CLIENT).name("Synthetic Client")
                    .email(UUID.randomUUID()+"@example.test").phone("01000000000").build());
            ClientInfo info=clients.saveAndFlush(ClientInfo.builder().user(client).representativeName("Synthetic Client")
                    .contact("01000000000").email("synthetic@example.test").companyName("Synthetic Company")
                    .businessNumber("1234567891").address("Synthetic Test Address").build());
            User expert=users.saveAndFlush(User.builder().userType(UserTypeEnum.EXPERT).name("Synthetic Expert")
                    .email(UUID.randomUUID()+"@example.test").phone("01000000000").build());
            var profile=profiles.saveAndFlush(ExpertProfile.createDefault(expert,"Synthetic Company"));
            var a=announcements.saveAndFlush(Announcement.builder().user(client).clientInfo(info)
                    .announcementCode("P57-"+UUID.randomUUID()).industry(IndustryTypeEnum.CONSTRUCTION)
                    .purpose(AnnouncementPurposeEnum.REQUIRED_LICENSE).jobType(JobTypeEnum.LICENSE)
                    .businessOwnerType(BusinessOwnerTypeEnum.CORPORATION).capital(new BigDecimal("1000000"))
                    .status(AnnouncementStatusEnum.CLOSED).progressStep(AnnouncementProgressStepEnum.STEP_3_EXPERT_SELECTION).selectionRound(1).build());
            var b=Bid.create(a,expert,new BigDecimal(amount));b.select(new BigDecimal(amount));bids.saveAndFlush(b);
            return new long[]{client.getId(),expert.getId(),b.getId(),a.getId()};
        });
        String code=jdbc.queryForObject("SELECT announcement_code FROM announcement WHERE id=?",String.class,values[3]);
        Reply result=send(values[0],UserTypeEnum.CLIENT,HttpMethod.POST,"/announcements/"+code+"/payments",
                Map.of("bid_id",values[2],"method",method.name()),"order");
        assertThat(result.status()).isEqualTo(201);
        return new Fixture(values[0],values[1],result.data().path("payment_id").asLong());
    }

    /** Creates the client request, expert bid, selection, and payment order through HTTP. */
    Fixture userJourneyOrder() throws Exception {
        long[] people = new TransactionTemplate(manager).execute(tx -> {
            User client = users.saveAndFlush(User.builder().userType(UserTypeEnum.CLIENT).name("Synthetic Journey Client")
                    .email(UUID.randomUUID()+"@example.test").phone("01000000000").build());
            clients.saveAndFlush(ClientInfo.builder().user(client).representativeName("Synthetic Journey Client")
                    .contact("01000000000").email("synthetic@example.test").companyName("Synthetic Journey Company")
                    .businessNumber("1234567891").address("Synthetic Test Address").build());
            User expert = users.saveAndFlush(User.builder().userType(UserTypeEnum.EXPERT).name("Synthetic Journey Expert")
                    .email(UUID.randomUUID()+"@example.test").phone("01000000000").build());
            var profile=ExpertProfile.createDefault(expert,"Synthetic Journey Expert");
            profile.updateVerificationStatus(VerificationStatusEnum.APPROVED,null);
            profiles.saveAndFlush(profile);
            return new long[]{client.getId(), expert.getId()};
        });
        var announcement = send(people[0],UserTypeEnum.CLIENT,HttpMethod.POST,"/announcements",Map.of(
                "industry","CONSTRUCTION","purpose","ETC","businessOwnerType","CORPORATION",
                "capital",1000000,"capitalScale",1000,"diagnosisReason","CAPITAL_CHANGE"),null);
        assertThat(announcement.status()).as("announcement create: %s",announcement.body()).isEqualTo(201);
        String code = announcement.data().path("announcement_code").asText();
        var bid=send(people[1],UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/job-posts/"+code+"/bids",Map.of("bid_amount",1000),null);
        assertThat(bid.status()).as("expert bid: %s",bid.body()).isEqualTo(201);
        long bidId = jdbc.queryForObject("SELECT id FROM bids WHERE announcement_code=?",Long.class,code);
        assertThat(send(people[0],UserTypeEnum.CLIENT,HttpMethod.PATCH,"/announcements/"+code+"/close",null,null).status()).isEqualTo(200);
        assertThat(send(people[0],UserTypeEnum.CLIENT,HttpMethod.PATCH,"/announcements/"+code+"/bids/"+bidId+"/select",
                Map.of("final_amount",1000),null).status()).isEqualTo(200);
        var created = send(people[0],UserTypeEnum.CLIENT,HttpMethod.POST,"/announcements/"+code+"/payments",
                Map.of("bid_id",bidId,"method","CARD"),"journey-order");
        assertThat(created.status()).as("payment order: %s",created.body()).isEqualTo(201);
        return new Fixture(people[0],people[1],created.data().path("payment_id").asLong());
    }
    Reply send(Long user,UserTypeEnum role,HttpMethod method,String route,Object body,String key) throws Exception {
        var headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);
        if(user!=null)headers.setBearerAuth(jwt.generateToken(user,role));if(key!=null)headers.set("Idempotency-Key",key);
        var r=http.exchange("http://127.0.0.1:"+port+"/api"+route,method,new HttpEntity<>(body,headers),String.class);
        return new Reply(r.getStatusCode().value(),mapper.readTree(r.getBody()).path("data"),r.getBody());
    }
    Reply prepare(Fixture f,String key,PaymentMethod method) throws Exception {
        return send(f.client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+f.payment()+"/attempts",Map.of("method",method.name()),key);
    }
    long ready(Fixture f) throws Exception {
        Reply r=prepare(f,"attempt",PaymentMethod.CARD);assertThat(r.status()).isEqualTo(200);return r.data().path("attempt_id").asLong();
    }
    Reply confirm(Fixture f,long a,String reference) throws Exception {
        return send(f.client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+f.payment()+"/attempts/"+a+"/confirmations",
                Map.of("confirmation_reference",reference),null);
    }
    Reply reconcile(Fixture f,long a) throws Exception {
        return send(f.client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+f.payment()+"/attempts/"+a+"/reconciliations",null,null);
    }
    PaymentGateway.Reference ref(long id){return attempts.findById(id).orElseThrow().reference();}
    PaymentWebhookPersistenceService.Receipt receive(long attempt,String event,String hint) {
        var r=ref(attempt);byte[] body=(event+"|"+r.attemptKey()+"|"+r.orderId()+"|"+hint).getBytes(StandardCharsets.UTF_8);
        return webhooks.receive(Map.of("X-Test-Signature",List.of("SYNTHETIC_SIGNATURE")),body);
    }
    long countAttempts(long payment){return jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE payment_id=?",Long.class,payment);}


 @Autowired FakeFinancialGateway finance;
 @Autowired FakeSubscriptionPgClient fakeSubscription;
 @Autowired com.capdi.backend.domain.subscription.service.SubscriptionService subscriptions;
 @Autowired FinancialReviewService review;
 @Autowired FinancialWorkflowService workflow;
 @Autowired FinancialWorkflowPersistenceService persistenceFinance;
 @Autowired ExpertFileRepository expertFiles;@Autowired BusinessRegistrationInfoRepository businessInfos;
 @Autowired SettlementBalanceRepository balancesFinance;@Autowired FinancialTaxInvoiceRepository taxInvoices;
 @MockitoSpyBean FinancialOperationRepository financeOperations;

 record Ready(Fixture fixture,long admin,long seller,long account){}
 long newAdmin(){return users.saveAndFlush(User.builder().userType(UserTypeEnum.ADMIN).name("Synthetic Admin")
   .email(UUID.randomUUID()+"@example.test").phone("01000000000").build()).getId();}
 long id(Reply r){assertThat(r.status()).as("response body: %s",r.body()).isEqualTo(200);return r.data().path("id").asLong();}
 Ready financialFixture() throws Exception {
  var f=order(PaymentMethod.CARD);long a=ready(f);assertThat(confirm(f,a,"financial-flow").status()).isEqualTo(200);long admin=newAdmin();
  Long infoId=new TransactionTemplate(manager).execute(tx->{
   var profile=profiles.findByUserId(f.expert()).orElseThrow();
   var file=expertFiles.saveAndFlush(ExpertFile.builder().expertProfile(profile).originalName("synthetic.pdf").storedName("synthetic.pdf")
     .filePath(uploads.resolve(UUID.randomUUID()+".pdf").toString()).fileSize(10L).mimeType(MimeTypeEnum.PDF).fileType(FileTypeEnum.BUSINESS_REGISTRATION).build());
   file.startOcr("synthetic",LocalDateTime.now());file.finishOcr("synthetic",OcrStatusEnum.SUCCEEDED,null);
   var info=businessInfos.saveAndFlush(BusinessRegistrationInfo.create(profile,file,"1234567891","Synthetic Person","Synthetic Company"));
   info.markConfirmed(file.getId(),file.getOcrRevision());return info.getId();
  });
  var seller=send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.PUT,"/expert/me/seller-draft",Map.of("business_registration_info_id",infoId),null);
  long sellerId=id(seller),account=account(f);
  var enrollment=send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/partner-enrollments",
    Map.of("account_id",account,"expected_seller_version",seller.data().path("version").asLong()),"enrollment");
  long op=id(enrollment);assertThat(execute(admin,op).data().path("state").asText()).isEqualTo("SUCCEEDED");
  completeService(f);
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/settlements",null,null).status()).isEqualTo(200);
  finance.reset();return new Ready(f,admin,sellerId,account);
 }
 void completeService(Fixture f) {
  Long announcement=jdbc.queryForObject("SELECT announcement_id FROM payments WHERE id=?",Long.class,f.payment());
  assertThat(jdbc.update("UPDATE announcement SET progress_step='STEP_7_COMPLETED' WHERE id=?",announcement)).isEqualTo(1);
 }
 long account(Fixture f) throws Exception {
  long revision=jdbc.queryForObject("SELECT COUNT(*) FROM expert_settlement_accounts a JOIN expert_profiles e ON e.id=a.expert_profile_id WHERE e.user_id=?",Long.class,f.expert());
  String number=String.format("%012d",123456L+revision);
  return id(send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/settlement-accounts",
   Map.of("bank","KB","number",number,"holder","Synthetic Person","contactName","Synthetic Person",
    "contactEmail","synthetic@example.test","contactPhone","01000000000"),null));
 }
 Reply execute(long admin,long operation) throws Exception {return send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/financial-operations/"+operation+"/execute",null,null);}
 Reply lookup(long admin,long operation) throws Exception {return send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/financial-operations/"+operation+"/reconciliations",null,null);}
 JsonNode balance(Ready r) throws Exception {var b=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+r.fixture().payment()+"/settlement",null,null);assertThat(b.status()).isEqualTo(200);return b.data();}
 long refund(Ready r,int amount,String key) throws Exception {
  long rid=id(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+r.fixture().payment()+"/refunds",Map.of("amount",amount),key));
  long version=send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/payments/"+r.fixture().payment()+"/refund-requests/"+rid,null,null).data().path("version").asLong();
  long approval=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+rid+"/decisions",
    Map.of("decision","APPROVED","expected_refund_version",version,"reason_code","SYNTHETIC_REVIEW"),null));
  return id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+rid+"/attempts",Map.of("approval_id",approval),key));
 }
 long payoutApproval(Ready r,int amount) throws Exception {
  return id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payout-approvals",
    Map.of("decision","APPROVED","expected_balance_version",balance(r).path("version").asLong(),"account_id",r.account(),
     "expected_account_revision",1,"amount",amount,"reason_code","SYNTHETIC_REVIEW"),null));
 }
 long payout(Ready r,long approval,String key) throws Exception {return id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payouts",Map.of("approval_id",approval),key));}
 void journalBalanced(Ready r){
  var sums=jdbc.query("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? GROUP BY movement_key",(rs,n)->rs.getBigDecimal(1),r.fixture().payment());
  assertThat(sums).isNotEmpty().allSatisfy(x->assertThat(x).isEqualByComparingTo("0"));
 }

 @Test void adminPaymentAndRefundManagementListsArePagedFilteredAndUseCanonicalRefundRows() throws Exception {
  var f=order(PaymentMethod.CARD);long attempt=ready(f);
  assertThat(confirm(f,attempt,"admin-list-paid").status()).isEqualTo(200);
  long admin=newAdmin();
  var paymentsPage=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments?paymentId="+f.payment()+
    "&status=PAID&method=CARD&paidFrom=2026-01-01&paidTo=2026-01-01&page=0&size=1",null,null);
  assertThat(paymentsPage.status()).isEqualTo(200);
  assertThat(paymentsPage.data().path("content")).hasSize(1);
  var item=paymentsPage.data().path("content").get(0);
  assertThat(item.path("payment_id").asLong()).isEqualTo(f.payment());
  assertThat(item.path("payment_status").asText()).isEqualTo("PAID");
  assertThat(item.path("method").asText()).isEqualTo("CARD");
  assertThat(item.path("client").path("user_id").asLong()).isEqualTo(f.client());
  assertThat(item.path("client").path("name").asText()).isEqualTo("Synthetic Client");
  assertThat(item.path("expert").path("user_id").asLong()).isEqualTo(f.expert());
  assertThat(item.path("expert").path("business_name").asText()).isEqualTo("Synthetic Company");
  assertThat(item.path("platform_fee_amount").decimalValue()).isEqualByComparingTo("100.00");
  assertThat(item.path("expert_settlement_amount").decimalValue()).isEqualByComparingTo("900.00");
  assertThat(item.path("latest_attempt_status").asText()).isEqualTo("SUCCEEDED");
  var detail=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+f.payment(),null,null);
  assertThat(detail.status()).isEqualTo(200);
  assertThat(detail.data().path("payment").path("payment_id").asLong()).isEqualTo(f.payment());
  assertThat(detail.data().path("attempts")).hasSize(1);
  assertThat(detail.data().path("attempts").get(0).path("status").asText()).isEqualTo("SUCCEEDED");
  assertThat(send(f.client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/admin/payments",null,null).status()).isEqualTo(403);
  assertThat(send(f.client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/admin/payments/"+f.payment(),null,null).status()).isEqualTo(403);
  assertThat(send(null,null,HttpMethod.GET,"/admin/payments",null,null).status()).isEqualTo(401);
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments?paymentId=999999999",null,null)
    .data().path("content")).isEmpty();

  var legacy=send(f.client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+f.payment()+"/refund-requests",
    Map.of("amount",100),"canonical-refund-key");
  var operational=send(f.client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+f.payment()+"/refunds",
    Map.of("amount",100),"canonical-refund-key");
  assertThat(legacy.status()).isEqualTo(200);assertThat(operational.status()).isEqualTo(200);
  long refundId=legacy.data().path("id").asLong();
  assertThat(operational.data().path("id").asLong()).isEqualTo(refundId);
  LocalDate refundDay=jdbc.queryForObject("SELECT DATE(created_at) FROM payment_refund_requests WHERE id=?",LocalDate.class,refundId);
  var refundPage=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/refunds?paymentId="+f.payment()+
    "&state=POLICY_HOLD&requestedFrom="+refundDay+"&requestedTo="+refundDay+"&page=0&size=10",null,null);
  assertThat(refundPage.status()).isEqualTo(200);
  assertThat(refundPage.data().path("totalElements").asLong()).isEqualTo(1);
  var refundItem=refundPage.data().path("content").get(0);
  assertThat(refundItem.path("refund_id").asLong()).isEqualTo(refundId);
  assertThat(refundItem.path("requested_amount").decimalValue()).isEqualByComparingTo("100");
  assertThat(refundItem.path("actual_refund_completed").asBoolean()).isFalse();
  assertThat(refundItem.path("reason_availability").asText()).isEqualTo("NOT_STORED_BY_CURRENT_SCHEMA");
  assertThat(refundPage.data().path("content")).hasSize(1);
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/refunds?paymentId=999999999",null,null)
    .data().path("content")).isEmpty();
  assertThat(send(f.client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/admin/refunds",null,null).status()).isEqualTo(403);
 }

 @Test void adminRefundDetailShowsApprovalAndOperationSeparatelyWithoutClaimingRefundCompletion() throws Exception {
  var r=financialFixture();long operation=refund(r,100,"admin-refund-detail");
  var detail=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/refunds/"+
    jdbc.queryForObject("SELECT refund_request_id FROM financial_operations WHERE id=?",Long.class,operation),null,null);
  assertThat(detail.status()).isEqualTo(200);
  assertThat(detail.data().path("refund").path("external_operation").path("operation_id").asLong()).isEqualTo(operation);
  assertThat(detail.data().path("refund").path("external_operation").path("state").asText()).isEqualTo("READY");
  assertThat(detail.data().path("refund").path("latest_admin_decision").path("decision").asText()).isEqualTo("APPROVED");
  assertThat(detail.data().path("refund").path("actual_refund_completed").asBoolean()).isFalse();
  assertThat(finance.submits).hasValue(0);
 }

 @Test void fullAndPartialRefundsAdjustOnlyOnConfirmedEvidenceAndCannotExceedGross() throws Exception {
  var r=financialFixture();long op=refund(r,300,"partial");
  finance.submitFunction=c->finance.evidence(c,FinancialGateway.State.PENDING);
  assertThat(execute(r.admin(),op).data().path("state").asText()).isEqualTo("PENDING");
  assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("0");
  assertThat(lookup(r.admin(),op).data().path("state").asText()).isEqualTo("SUCCEEDED");
  assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("300");
  assertThat(balance(r).path("held").asBoolean()).isTrue();
  var blockedApproval=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payout-approvals",
   Map.of("decision","APPROVED","expected_balance_version",balance(r).path("version").asLong(),"account_id",r.account(),
    "expected_account_revision",1,"amount",630,"reason_code","REFUND_POLICY_HOLD"),null);
  assertThat(blockedApproval.status()).isEqualTo(409);
  finance.submitFunction=c->finance.evidence(c,FinancialGateway.State.SUCCEEDED);
  long rest=refund(r,700,"remaining");execute(r.admin(),rest);
  assertThat(balance(r).path("net").decimalValue()).isEqualByComparingTo("0");
  assertThat(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+r.fixture().payment()+"/refunds",Map.of("amount",1),"over").status()).isEqualTo(409);
  int writes=finance.submits.get();execute(r.admin(),rest);lookup(r.admin(),rest);assertThat(finance.submits).hasValue(writes);journalBalanced(r);
 }
 @Test void unknownRefundNeverResubmitsAndLookupRecoversOriginalOperation() throws Exception {
  var r=financialFixture();long op=refund(r,100,"timeout");
  finance.submitFunction=c->{throw new FinancialGatewayException(FinancialGatewayException.Failure.TIMEOUT);};
  assertThat(execute(r.admin(),op).data().path("state").asText()).isEqualTo("UNKNOWN");execute(r.admin(),op);assertThat(finance.submits).hasValue(1);
  assertThat(lookup(r.admin(),op).data().path("state").asText()).isEqualTo("SUCCEEDED");
  assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("100");assertThat(finance.submits).hasValue(1);journalBalanced(r);
 }
 @Test void providerSuccessThenPersistenceFailureRecoversWithoutSecondRefund() throws Exception {
  var r=financialFixture();long op=refund(r,100,"db-failure");
  finance.submitFunction=c->{var e=finance.evidence(c,FinancialGateway.State.SUCCEEDED);doThrow(new IllegalStateException("synthetic storage failure")).when(financeOperations).flush();return e;};
  assertThat(execute(r.admin(),op).data().path("state").asText()).isEqualTo("UNKNOWN");reset(financeOperations);
  assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("0");
  lookup(r.admin(),op);assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("100");assertThat(finance.submits).hasValue(1);journalBalanced(r);
 }
 @Test void wrongProviderAmountDoesNotChangeFinancialBalances() throws Exception {
  var r=financialFixture();long op=refund(r,100,"wrong-proof");
  finance.submitFunction=c->{var e=finance.evidence(c,FinancialGateway.State.SUCCEEDED);return new FinancialGateway.Evidence(c.reference(),e.externalId(),e.state(),new BigDecimal("101"),"KRW",false,false,e.ntsState());};
  assertThat(execute(r.admin(),op).data().path("state").asText()).isEqualTo("UNKNOWN");
  assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("0");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement_adjustments WHERE payment_id=?",Long.class,r.fixture().payment())).isZero();
 }
 @Test void partnerDuplicateRegistrationIsReusedAndPrivateFieldsAreEncrypted() throws Exception {
  var r=financialFixture();
  var seller=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/seller-draft",null,null);
  var repeated=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/partner-enrollments",
    Map.of("account_id",r.account(),"expected_seller_version",seller.data().path("version").asLong()),"another-key");
  assertThat(repeated.status()).isEqualTo(200);assertThat(finance.submits).hasValue(0);
  String cipher=jdbc.queryForObject("SELECT encrypted_details FROM expert_settlement_accounts WHERE id=?",String.class,r.account());
  assertThat(cipher).doesNotContain("000000123456","Synthetic Person","synthetic@example.test");
  var response=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlement-accounts/"+r.account(),null,null);
  assertThat(response.data().path("masked_number").asText()).isEqualTo("****3456");
  assertThat(response.data().toString()).doesNotContain("000000123456","encrypted_details");
 }
 @Test void accountIdorAndClientOrForgedAdminRolesAreDenied() throws Exception {
  var r=financialFixture();var other=order(PaymentMethod.CARD);
  assertThat(send(other.expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlement-accounts/"+r.account(),null,null).status()).isEqualTo(403);
  assertThat(send(r.fixture().client(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+r.fixture().payment()+"/settlement",null,null).status()).isEqualTo(403);
  assertThat(send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payouts",Map.of("approval_id",1),"fake").status()).isEqualTo(403);
  assertThat(send(null,null,HttpMethod.POST,"/admin/financial-operations/1/execute",null,null).status()).isEqualTo(401);
 }
 @Test void accountChangeInvalidatesPreviousApprovalAndUnsentReservation() throws Exception {
  var r=financialFixture();long approval=payoutApproval(r,900);long op=payout(r,approval,"payout-key");
  account(r.fixture());
  var stopped=execute(r.admin(),op);
  assertThat(stopped.data().path("state").asText()).isEqualTo("BLOCKED");assertThat(finance.submits).hasValue(0);
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("0");
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payouts",Map.of("approval_id",approval),"another-key").status()).isEqualTo(409);
  journalBalanced(r);
 }
 @Test void payoutPendingIsNotPaidAndUnknownBlocksNewAccountChange() throws Exception {
  var r=financialFixture();long approval=payoutApproval(r,900);long op=payout(r,approval,"pending");
  finance.submitFunction=c->finance.evidence(c,FinancialGateway.State.PENDING);
  execute(r.admin(),op);assertThat(balance(r).path("paid").decimalValue()).isEqualByComparingTo("0");
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("900");
  assertThat(send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/settlement-accounts",
    Map.of("bank","KB","number","000000123457","holder","Synthetic Person","contactName","Synthetic Person","contactEmail","synthetic@example.test","contactPhone","01000000000"),null).status()).isEqualTo(409);
  lookup(r.admin(),op);assertThat(balance(r).path("paid").decimalValue()).isEqualByComparingTo("900");
  execute(r.admin(),op);assertThat(finance.submits).hasValue(1);journalBalanced(r);
 }
 @Test void payoutFailureReleasesReservationAndRefundAfterPaidCreatesRecoverable() throws Exception {
  var r=financialFixture();long a=payoutApproval(r,900),op=payout(r,a,"failed");
  finance.submitFunction=c->finance.evidence(c,FinancialGateway.State.FAILED);execute(r.admin(),op);
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("0");
  a=payoutApproval(r,900);op=payout(r,a,"retry-new-approval");
  finance.submitFunction=c->finance.evidence(c,FinancialGateway.State.SUCCEEDED);execute(r.admin(),op);
  long refund=refund(r,100,"post-payout-refund");execute(r.admin(),refund);
  assertThat(balance(r).path("recoverable").decimalValue()).isEqualByComparingTo("90");
  assertThat(balance(r).path("available").decimalValue()).isEqualByComparingTo("0");assertThat(balance(r).path("held").asBoolean()).isTrue();journalBalanced(r);
 }
 @Test void concurrentApprovalsRequireLatestBalanceVersion() throws Exception {
  var r=financialFixture();long version=balance(r).path("version").asLong();
  var request=Map.of("decision","APPROVED","expected_balance_version",version,"account_id",r.account(),"expected_account_revision",1,"amount",900,"reason_code","SYNTHETIC_REVIEW");
  var pool=Executors.newFixedThreadPool(2);
  try {
   var first=pool.submit(()->send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payout-approvals",request,null).status());
   var second=pool.submit(()->send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payout-approvals",request,null).status());
   assertThat(List.of(first.get(),second.get())).containsExactlyInAnyOrder(200,409);
  }finally{pool.shutdownNow();}
 }
 @Test void duplicatePayoutAndUnapprovedPaymentCannotReserveMoney() throws Exception {
  var r=financialFixture();
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payouts",Map.of("approval_id",999999),"none").status()).isEqualTo(404);
  long a=payoutApproval(r,900),op=payout(r,a,"same");
  assertThat(payout(r,a,"same")).isEqualTo(op);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payouts",Map.of("approval_id",a),"different").status()).isEqualTo(409);
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("900");assertThat(finance.submits).hasValue(0);
 }
 long party(Ready r,String role,Long subject) throws Exception {
  Map<String,Object> body=new HashMap<>(Map.of("role",role,"brn","1234567891","name","Synthetic Party","representativeName","Synthetic Person","email","synthetic@example.test"));
  if(subject!=null)body.put("subject_user_id",subject);
  return id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/billing-party-snapshots",body,null));
 }
 long party(Ready r,String role,Long subject,String brn,String name) throws Exception {
  Map<String,Object> body=new HashMap<>(Map.of("role",role,"brn",brn,"name",name,"representativeName",name+" Representative","email","synthetic@example.test"));
  if(subject!=null)body.put("subject_user_id",subject);
  return id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/billing-party-snapshots",body,null));
 }
 @Test void invoiceIssuanceNtsFailureAndCorrectionPreserveOriginalDocument() throws Exception {
  taxAuthorized.set(true);var r=financialFixture();internalProfile(r,0);long supplier=party(r,"PLATFORM",null),recipient=party(r,"EXPERT",r.fixture().expert());
  long sd=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/settlement-drafts",null,null));
  long draft=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/settlement-drafts/"+sd+"/tax-invoice-drafts",Map.of("kind","PLATFORM_TO_EXPERT"),"invoice"));
  var body=Map.of("supplier_snapshot_id",supplier,"recipient_snapshot_id",recipient,"supply",90,"vat",10,"taxation","TAXABLE","write_date","2026-01-01");
  long invoice=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-invoice-drafts/"+draft+"/invoices",body,null));
  var internalBody=Map.<String,Object>of("kind","PLATFORM_TO_EXPERT","supplier_snapshot_id",supplier,"recipient_snapshot_id",recipient,
    "supply",90,"vat",10,"total",100,"taxation","TAXABLE","write_date","2026-01-01","items",List.of(Map.of("item_code","SERVICE","supply",90,"vat",10)));
  long doc=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/tax-documents",internalBody,"canonical-doc"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+doc+"/reviews",Map.of("approve",true,"expected_version",0,"reason_code","REVIEW"),null).status()).isEqualTo(200);
  long execution=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+doc+"/execution-requests",Map.of("expected_version",1),"tax-op"));
  long op=taxPersistence.canonicalOperationId(r.admin(),execution);
  assertThat(id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/financial-tax-invoices/"+invoice+"/attempts",null,"tax-op"))).isEqualTo(op);
  finance.submitFunction=c->{var e=finance.evidence(c,FinancialGateway.State.SUCCEEDED);return new FinancialGateway.Evidence(e.reference(),e.externalId(),e.state(),e.amount(),e.currency(),false,false,FinancialGateway.NtsState.FAILED);};
  execute(r.admin(),op);
  var result=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/financial-tax-invoices/"+invoice,null,null);
  assertThat(result.data().path("issued").asBoolean()).isTrue();assertThat(result.data().path("nts_state").asText()).isEqualTo("FAILED");
  lookup(r.admin(),op);int writes=finance.submits.get();
  long duplicateDraft=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/settlement-drafts/"+sd+"/tax-invoice-drafts",Map.of("kind","PLATFORM_TO_EXPERT"),"duplicate-base"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-invoice-drafts/"+duplicateDraft+"/invoices",body,null).status()).isEqualTo(409);
  long correctionDraft=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/settlement-drafts/"+sd+"/tax-invoice-drafts",
    Map.of("kind","PLATFORM_TO_EXPERT","original_draft_id",draft),"corrected"));
  var correction=new HashMap<String,Object>(body);correction.put("supply",-90);correction.put("vat",-10);
  correction.put("original_invoice_id",invoice);correction.put("modification","CANCELLATION_OF_CONTRACT");
  long next=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-invoice-drafts/"+correctionDraft+"/invoices",correction,null));
  assertThat(next).isNotEqualTo(invoice);
  var correctionDocBody=Map.<String,Object>ofEntries(Map.entry("kind","PLATFORM_TO_EXPERT"),Map.entry("supplier_snapshot_id",supplier),
    Map.entry("recipient_snapshot_id",recipient),Map.entry("original_document_id",doc),Map.entry("modification","CANCELLATION_OF_CONTRACT"),
    Map.entry("supply",-90),Map.entry("vat",-10),Map.entry("total",-100),Map.entry("taxation","TAXABLE"),Map.entry("write_date","2026-01-01"),
    Map.entry("items",List.of(Map.of("item_code","CANCELLATION","supply",-90,"vat",-10))));
  long correctionDoc=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/tax-documents",correctionDocBody,"canonical-correction"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+correctionDoc+"/reviews",Map.of("approve",true,"expected_version",0,"reason_code","CORRECTION_REVIEW"),null).status()).isEqualTo(200);
  long correctionExecution=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+correctionDoc+"/execution-requests",Map.of("expected_version",1),"correction-op"));
  assertThat(taxPersistence.canonicalOperationId(r.admin(),correctionExecution)).isNotNull();
  assertThat(taxInvoices.findById(invoice).orElseThrow().getSupply()).isEqualByComparingTo("90");
  assertThat(taxInvoices.findById(next).orElseThrow().getSupply()).isEqualByComparingTo("-90");assertThat(finance.submits).hasValue(writes);
 }
 @Test void lookupLeasePreventsTwoWorkersAndExpiresWithoutResubmission() throws Exception {
  var r=financialFixture();long op=refund(r,100,"lease");
  finance.submitFunction=c->{throw new FinancialGatewayException(FinancialGatewayException.Failure.TIMEOUT);};execute(r.admin(),op);
  var first=persistenceFinance.claimWorker(op);var second=persistenceFinance.claimWorker(op);
  assertThat(first.execute()).isTrue();assertThat(second.execute()).isFalse();
  ((MutableClock)clock).advance(46);var recovered=persistenceFinance.claimWorker(op);assertThat(recovered.execute()).isTrue();
  assertThatThrownBy(()->persistenceFinance.complete(first,finance.evidence(first.command(),FinancialGateway.State.SUCCEEDED))).isInstanceOf(CustomException.class);
  persistenceFinance.complete(recovered,finance.evidence(recovered.command(),FinancialGateway.State.SUCCEEDED));
  assertThat(finance.submits).hasValue(1);journalBalanced(r);
 }
 @Test void lookupWorkerHasBoundedBackoffAndNeverSubmitsWrites() throws Exception {
  var r=financialFixture();long op=refund(r,100,"worker");
  finance.submitFunction=c->{throw new FinancialGatewayException(FinancialGatewayException.Failure.TIMEOUT);};execute(r.admin(),op);
  finance.lookupFunction=c->finance.evidence(c,FinancialGateway.State.PENDING);
  for(int i=0;i<8;i++){((MutableClock)clock).advance(4000);workflow.runDue();}
  assertThat(financeOperations.findById(op).orElseThrow().getState()).isEqualTo(FinancialOperation.State.BLOCKED);
  assertThat(financeOperations.findById(op).orElseThrow().getLookupCount()).isEqualTo(8);assertThat(finance.submits).hasValue(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operation_audits WHERE operation_id=?",Long.class,op)).isGreaterThan(8);
 }

 @Test void providerConfigurationChangeCannotMoveAnExistingOperationToAnotherStore() throws Exception {
  var r=financialFixture();long op=refund(r,100,"provider-change");
  finance.providerIdentity=new FinancialGateway.Identity("TEST_FAKE","synthetic-merchant","other-store","TEST");
  assertThat(execute(r.admin(),op).data().path("state").asText()).isEqualTo("BLOCKED");
  assertThat(finance.submits).hasValue(0);assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("0");
 }
 @Test void reviewHoldCannotBeUsedAsRefundApproval() throws Exception {
  var r=financialFixture();long rid=id(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+r.fixture().payment()+"/refunds",Map.of("amount",100),"hold"));
  long approval=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+rid+"/decisions",
    Map.of("decision","HOLD","expected_refund_version",0,"reason_code","MORE_INFORMATION"),null));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+rid+"/attempts",Map.of("approval_id",approval),"hold-op").status()).isEqualTo(409);
  assertThat(finance.submits).hasValue(0);
 }
 @Test void readonlyHistoryAndClientRefundDecisionAreScopedAndContainNoPrivateDetails() throws Exception {
  var r=financialFixture();long op=refund(r,100,"history");execute(r.admin(),op);
  var accountList=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlement-accounts",null,null);
  assertThat(accountList.status()).isEqualTo(200);assertThat(accountList.data().isArray()).isTrue();
  assertThat(accountList.data().toString()).doesNotContain("000000123456","encrypted_details");
  var audit=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/financial-operations/"+op+"/audits",null,null);
  assertThat(audit.status()).isEqualTo(200);assertThat(audit.data().size()).isGreaterThanOrEqualTo(3);
  var lines=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+r.fixture().payment()+"/ledger",null,null);
  assertThat(lines.status()).isEqualTo(200);assertThat(lines.data().size()).isGreaterThanOrEqualTo(6);
  Long refundId=financeOperations.findById(op).orElseThrow().getRefundRequestId();
  var decision=send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/payments/"+r.fixture().payment()+"/refunds/"+refundId,null,null);
  assertThat(decision.status()).isEqualTo(200);assertThat(decision.data().path("approval_decision").asText()).isEqualTo("APPROVED");
  var other=order(PaymentMethod.CARD);
  assertThat(send(other.client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/payments/"+r.fixture().payment()+"/refunds/"+refundId,null,null).status()).isEqualTo(403);
  assertThat(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/admin/financial-operations/"+op+"/audits",null,null).status()).isEqualTo(403);
 }
 @Test void rejectedRefundReleasesBusinessHoldWithoutRecordingProviderFailure() throws Exception {
  var r=financialFixture();long rid=id(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+r.fixture().payment()+"/refunds",Map.of("amount",100),"reject"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+rid+"/decisions",
    Map.of("decision","REJECTED","expected_refund_version",0,"reason_code","NOT_ELIGIBLE"),null).status()).isEqualTo(200);
  var status=send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/payments/"+r.fixture().payment()+"/refunds/"+rid,null,null);
  assertThat(status.data().path("state").asText()).isEqualTo("REJECTED");
  assertThat(payoutApproval(r,900)).isPositive();assertThat(finance.submits).hasValue(0);
 }
 @Test void payoutCanBeHeldBeforeAccountExistsButCannotBeApprovedWithoutAnAccount() throws Exception {
  var f=order(PaymentMethod.CARD);long attempt=ready(f);confirm(f,attempt,"hold-no-account");completeService(f);long admin=newAdmin();
  var initialized=send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/settlements",null,null);
  var body=new HashMap<String,Object>(Map.of("decision","HOLD","expected_balance_version",initialized.data().path("version").asLong(),"amount",900,"reason_code","ACCOUNT_REQUIRED"));
  var hold=send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/payout-approvals",body,null);
  assertThat(hold.status()).isEqualTo(200);assertThat(hold.data().path("reason_code").asText()).isEqualTo("ACCOUNT_REQUIRED");
  body.put("decision","APPROVED");body.put("expected_balance_version",hold.data().path("balance_version").asLong());
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/payout-approvals",body,null).status()).isEqualTo(400);
  assertThat(finance.submits).hasValue(0);
 }

 @Test void settlementRequiresRecordedServiceCompletionAndUsesPolicyV1Allocation() throws Exception {
  var f=order(PaymentMethod.CARD);long attempt=ready(f);confirm(f,attempt,"settlement-before-completion");long admin=newAdmin();
  String path="/admin/payments/"+f.payment()+"/settlements";
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,path,null,null).status()).isEqualTo(409);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement_balances WHERE payment_id=?",Long.class,f.payment())).isZero();
  completeService(f);
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,path,null,null).status()).isEqualTo(200);
  var balance=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+f.payment()+"/settlement",null,null).data();
  assertThat(balance.path("platform").decimalValue()).isEqualByComparingTo("100.00");
  assertThat(balance.path("expert").decimalValue()).isEqualByComparingTo("900.00");
  long draftId=balance.path("settlement_draft_id").asLong();
  assertThat(draftId).isPositive();
  assertThat(balance.path("settlement_draft_state").asText()).isEqualTo("POLICY_HOLD");
  assertThat(balance.path("fee_policy_version").asText()).isEqualTo(SettlementPolicyV1.VERSION);
  assertThat(balance.path("platform_amount_snapshot").decimalValue()).isEqualByComparingTo("100.00");
  assertThat(balance.path("expert_amount_snapshot").decimalValue()).isEqualByComparingTo("900.00");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_settlement_drafts WHERE payment_id=?",Integer.class,f.payment())).isEqualTo(1);
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,path,null,null).status()).isEqualTo(200);
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/settlement-drafts",null,null).data().path("id").asLong()).isEqualTo(draftId);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_settlement_drafts WHERE payment_id=?",Integer.class,f.payment())).isEqualTo(1);
 }

 @Test void repeatedIdenticalPayoutApprovalReusesTheSameApproval() throws Exception {
  var r=financialFixture();long first=payoutApproval(r,900);long second=payoutApproval(r,900);
  assertThat(second).isEqualTo(first);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_approvals WHERE payment_id=? AND kind='PAYOUT'",Long.class,r.fixture().payment())).isEqualTo(1);
 }

 @Test void approvedPayoutRemainsPendingWhenExternalPayoutProviderIsUnavailable() throws Exception {
  var r=financialFixture();finance.enabled=false;
  var body=Map.of("decision","APPROVED","expected_balance_version",balance(r).path("version").asLong(),
   "account_id",r.account(),"expected_account_revision",1,"amount",900,"reason_code","PAYOUT_PROVIDER_UNAVAILABLE");
  var approved=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payout-approvals",body,null);
  assertThat(approved.status()).isEqualTo(200);
  assertThat(approved.data().path("state").asText()).isEqualTo("APPROVED");
  assertThat(approved.data().path("execution_state").asText()).isEqualTo("PENDING_EXTERNAL_PROVIDER");
  assertThat(finance.submits).hasValue(0);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE payment_id=? AND kind='PAYOUT'",Long.class,r.fixture().payment())).isZero();
 }

 @Test void legacyPayoutReservationIsCanonicalAliasAndStaysPendingWithoutProvider() throws Exception {
  var r=financialFixture();internalProfile(r,0);finance.enabled=false;
  String path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,
   Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"legacy-pending"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",
   Map.of("decision","APPROVED","expected_version",0,"reason_code","PENDING_PROVIDER"),null).status()).isEqualTo(200);
  var first=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/payout-reservations",null,null);
  assertThat(first.status()).isEqualTo(200);
  long alias=first.data().path("id").asLong();
  assertThat(first.data().path("execution_state").asText()).isEqualTo("PENDING_EXTERNAL_PROVIDER");
  assertThat(first.data().path("financial_operation_id").isNull()).isTrue();
  assertThat(id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/payout-reservations",null,null))).isEqualTo(alias);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_payouts WHERE review_id=?",Integer.class,review)).isZero();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE approval_id=?",Integer.class,
    jdbc.queryForObject("SELECT approval_id FROM payout_compatibility_links WHERE id=?",Long.class,alias))).isZero();
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("0");
  var adminList=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+r.fixture().payment()+"/internal-payouts",null,null);
  var expertList=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlements/"+r.fixture().payment()+"/payouts",null,null);
  assertThat(adminList.data().get(0).path("id").asLong()).isEqualTo(alias);
  assertThat(expertList.data().get(0).path("state").asText()).isEqualTo(adminList.data().get(0).path("state").asText());
  finance.enabled=true;
  var upgraded=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/payout-reservations",null,null);
  assertThat(upgraded.data().path("financial_operation_id").asLong()).isPositive();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE approval_id=?",Integer.class,
    jdbc.queryForObject("SELECT approval_id FROM payout_compatibility_links WHERE id=?",Long.class,alias))).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_payouts WHERE review_id=?",Integer.class,review)).isZero();
 }

 @Test void pendingCompatibilityAliasCannotCreateOperationAfterProfileRevisionChanges() throws Exception {
  var r=financialFixture();internalProfile(r,0);finance.enabled=false;
  String path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,
   Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"stale-pending-alias"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",
   Map.of("decision","APPROVED","expected_version",0,"reason_code","PENDING_PROVIDER"),null).status()).isEqualTo(200);
  long alias=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/payout-reservations",null,null));
  internalProfile(r,1);
  finance.enabled=true;
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/payout-reservations",null,null).status()).isEqualTo(409);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE approval_id=(SELECT approval_id FROM payout_compatibility_links WHERE id=?)",Integer.class,alias)).isZero();
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("0");
 }

 @Test void legacyAndCanonicalPayoutPathsCannotReserveTheSamePayment() throws Exception {
  var r=financialFixture();internalProfile(r,0);payoutApproval(r,900);
  String path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  var review=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,
   Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"legacy-after-canonical");
  long reviewId=id(review);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+reviewId+"/decisions",
   Map.of("decision","APPROVED","expected_version",0,"reason_code","SYNTHETIC_REVIEW"),null).status()).isEqualTo(200);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+reviewId+"/payout-reservations",null,null).status()).isEqualTo(409);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_payouts WHERE review_id=?",Long.class,reviewId)).isZero();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE payment_id=? AND kind='PAYOUT'",Long.class,r.fixture().payment())).isZero();
 }

 @Test void payoutTimeoutKeepsReservationAndLookupCompletesWithoutSendingAgain() throws Exception {
  var r=financialFixture();long approval=payoutApproval(r,900),op=payout(r,approval,"payout-timeout");
  finance.submitFunction=c->{throw new FinancialGatewayException(FinancialGatewayException.Failure.TIMEOUT);};
  assertThat(execute(r.admin(),op).data().path("state").asText()).isEqualTo("UNKNOWN");
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("900");
  assertThat(balance(r).path("paid").decimalValue()).isEqualByComparingTo("0");
  execute(r.admin(),op);assertThat(finance.submits).hasValue(1);
  assertThat(lookup(r.admin(),op).data().path("state").asText()).isEqualTo("SUCCEEDED");
  assertThat(balance(r).path("paid").decimalValue()).isEqualByComparingTo("900");
  assertThat(finance.submits).hasValue(1);journalBalanced(r);
 }
 @Test void sameProviderCancellationCannotBeAssignedToTwoFinancialTransactions() throws Exception {
  var first=financialFixture();var second=financialFixture();
  long one=refund(first,100,"first-provider-id"),two=refund(second,100,"second-provider-id");
  finance.submitFunction=c->new FinancialGateway.Evidence(c.reference(),"synthetic-shared-cancellation",FinancialGateway.State.SUCCEEDED,
    c.payload().path("amount").decimalValue(),"KRW",false,false,FinancialGateway.NtsState.NOT_SENT);
  assertThat(execute(first.admin(),one).data().path("state").asText()).isEqualTo("SUCCEEDED");
  assertThat(execute(second.admin(),two).data().path("state").asText()).isEqualTo("UNKNOWN");
  assertThat(balance(first).path("refunded").decimalValue()).isEqualByComparingTo("100");
  assertThat(balance(second).path("refunded").decimalValue()).isEqualByComparingTo("0");
  journalBalanced(first);journalBalanced(second);
 }
 @Test void twoConcurrentWorkersOnlyPerformOneProviderLookupAndOneAdjustment() throws Exception {
  var r=financialFixture();long op=refund(r,100,"concurrent-workers");
  finance.submitFunction=c->{throw new FinancialGatewayException(FinancialGatewayException.Failure.TIMEOUT);};
  execute(r.admin(),op);
  CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
  finance.lookupFunction=c->{
   entered.countDown();
   try {if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("Synthetic lookup latch timeout");}
   catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError();}
   return finance.evidence(c,FinancialGateway.State.SUCCEEDED);
  };
  var pool=Executors.newFixedThreadPool(2);
  try {
   var first=pool.submit(()->workflow.reconcile(r.admin(),op));
   assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
   var second=pool.submit(()->workflow.reconcile(r.admin(),op));
   assertThat(second.get(10,TimeUnit.SECONDS).getState()).isEqualTo("UNKNOWN");
   assertThat(finance.lookups).hasValue(1);release.countDown();
   assertThat(first.get(10,TimeUnit.SECONDS).getState()).isEqualTo("SUCCEEDED");
   assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("100");
   assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement_adjustments WHERE operation_id=?",Long.class,op)).isEqualTo(1);
  }finally{release.countDown();pool.shutdownNow();}
 }
 @Test void exhaustedUnknownPayoutStillBlocksAccountChangesAndNewPayouts() throws Exception {
  var r=financialFixture();long approval=payoutApproval(r,300),op=payout(r,approval,"exhausted-payout");
  finance.submitFunction=c->{throw new FinancialGatewayException(FinancialGatewayException.Failure.TIMEOUT);};execute(r.admin(),op);
  finance.lookupFunction=c->finance.evidence(c,FinancialGateway.State.PENDING);
  for(int i=0;i<8;i++){((MutableClock)clock).advance(4000);workflow.runDue();}
  assertThat(financeOperations.findById(op).orElseThrow().getState()).isEqualTo(FinancialOperation.State.BLOCKED);
  assertThat(send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/settlement-accounts",
    Map.of("bank","KB","number","000000123457","holder","Synthetic Person","contactName","Synthetic Person","contactEmail","synthetic@example.test","contactPhone","01000000000"),null).status()).isEqualTo(409);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/payout-approvals",
    Map.of("decision","APPROVED","expected_balance_version",balance(r).path("version").asLong(),"account_id",r.account(),"expected_account_revision",1,"amount",100,"reason_code","REVIEWED"),null).status()).isEqualTo(409);
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("300");assertThat(finance.submits).hasValue(1);
 }
 @Test void exhaustedUnknownRefundDoesNotPermitAnotherCancelAttempt() throws Exception {
  var r=financialFixture();long op=refund(r,100,"exhausted-refund");
  finance.submitFunction=c->{throw new FinancialGatewayException(FinancialGatewayException.Failure.TIMEOUT);};execute(r.admin(),op);
  finance.lookupFunction=c->finance.evidence(c,FinancialGateway.State.PENDING);
  for(int i=0;i<8;i++){((MutableClock)clock).advance(4000);workflow.runDue();}
  long next=id(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+r.fixture().payment()+"/refunds",Map.of("amount",100),"new-request"));
  long approval=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+next+"/decisions",
    Map.of("decision","APPROVED","expected_refund_version",0,"reason_code","REVIEWED"),null));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+next+"/attempts",Map.of("approval_id",approval),"new-cancel").status()).isEqualTo(409);
  assertThat(finance.submits).hasValue(1);
 }

 long internalProfile(Ready r,long expected) throws Exception {
  Long info=jdbc.queryForObject("SELECT business_info_id FROM expert_seller_drafts WHERE id=?",Long.class,r.seller());
  var reply=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/settlement-profiles",
   Map.of("business_info_id",info,"business_type","SOLE_PROPRIETOR","virtual_token","virtual_synthetic_account","expected_revision",expected),null);
  assertThat(reply.status()).isEqualTo(200);assertThat(reply.data().path("bank_verified").asBoolean()).isFalse();
  assertThat(reply.data().toString()).doesNotContain("virtual_synthetic_account");
  var reviewed=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/settlement-profiles/"+reply.data().path("id").asLong()+"/reviews",
   Map.of("profile_revision",reply.data().path("revision").asLong(),"decision","APPROVED","documents","ACCEPTED","reason_code","SYNTHETIC_DOCUMENT_REVIEW"),"profile-review");assertThat(reviewed.status()).isEqualTo(200);
  return reply.data().path("revision").asLong();
 }
 @Test void internalReviewWorksWithoutProviderAndAccountChangeInvalidatesIt() throws Exception {
  var r=financialFixture();finance.reset();long profile=internalProfile(r,0);
  finance.enabled=false;
  var path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  var request=Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",profile);
  var review=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,request,"internal-review");long reviewId=id(review);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,request,"internal-review").data().path("id").asLong()).isEqualTo(reviewId);
  var decision=Map.of("decision","APPROVED","expected_version",0,"reason_code","LOCAL_REVIEW");
  var approved=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+reviewId+"/decisions",decision,null);
  assertThat(approved.status()).isEqualTo(200);assertThat(approved.data().path("state").asText()).isEqualTo("APPROVED");
  assertThat(approved.data().path("execution_state").asText()).isEqualTo("PENDING_EXTERNAL_PROVIDER");assertThat(approved.data().path("payout_executable").asBoolean()).isFalse();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_approvals WHERE settlement_review_id=? AND kind='PAYOUT'",Long.class,reviewId)).isEqualTo(1);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+reviewId+"/decisions",decision,null).status()).isEqualTo(200);
  internalProfile(r,1);
  var history=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,path,null,null);assertThat(history.data().get(0).path("snapshot_current").asBoolean()).isFalse();
  assertThat(finance.submits).hasValue(0);assertThat(finance.lookups).hasValue(0);journalBalanced(r);
 }
 @Test void legacyReviewAndCanonicalApprovalShareOneDurableApprovalAndProjection() throws Exception {
  var r=financialFixture();internalProfile(r,0);String path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,
    Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"approval-bridge"));
  var decision=Map.of("decision","APPROVED","expected_version",0,"reason_code","BRIDGED_REVIEW");
  var first=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",decision,null);
  assertThat(first.status()).isEqualTo(200);assertThat(first.data().path("id").asLong()).isEqualTo(review);
  assertThat(first.data().path("state").asText()).isEqualTo("APPROVED");
  Long approvalId=jdbc.queryForObject("SELECT id FROM financial_approvals WHERE settlement_review_id=?",Long.class,review);
  assertThat(jdbc.queryForObject("SELECT approval_source FROM financial_approvals WHERE id=?",String.class,approvalId)).isEqualTo("SETTLEMENT_REVIEW");
  assertThat(jdbc.queryForObject("SELECT account_revision FROM financial_approvals WHERE id=?",Long.class,approvalId)).isEqualTo(1L);
  assertThat(jdbc.queryForObject("SELECT balance_version FROM financial_approvals WHERE id=?",Long.class,approvalId))
    .isEqualTo(jdbc.queryForObject("SELECT balance_version FROM settlement_reviews WHERE id=?",Long.class,review));
  var approvals=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+r.fixture().payment()+"/payout-approvals",null,null);
  assertThat(approvals.status()).isEqualTo(200);
  assertThat(approvals.data().get(0).path("id").asLong()).isEqualTo(approvalId);
  var repeated=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",decision,null);
  assertThat(repeated.status()).isEqualTo(200);assertThat(repeated.data().path("id").asLong()).isEqualTo(review);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_approvals WHERE settlement_review_id=?",Long.class,review)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE payment_id=? AND kind='PAYOUT'",Long.class,r.fixture().payment())).isZero();
  jdbc.update("UPDATE settlement_reviews SET state='ON_HOLD',reason_code='LEGACY_DRIFT' WHERE id=?",review);
  var projected=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,path,null,null);
  assertThat(projected.data().get(0).path("id").asLong()).isEqualTo(review);
  assertThat(projected.data().get(0).path("state").asText()).isEqualTo("APPROVED");
  assertThat(projected.data().get(0).path("reason_code").asText()).isEqualTo("BRIDGED_REVIEW");
 }
 @Test void internalSettlementListsEnforceRolesAndOwnership() throws Exception {
  var r=financialFixture();internalProfile(r,0);
  var list=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlements",null,null);assertThat(list.status()).isEqualTo(200);
  assertThat(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/expert/me/settlements",null,null).status()).isEqualTo(403);
  assertThat(send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/admin/settlements",null,null).status()).isEqualTo(403);
  assertThat(send(r.fixture().client(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlements",null,null).status()).isEqualTo(403);
  var other=order(PaymentMethod.CARD);
  assertThat(send(other.expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlements/"+r.fixture().payment(),null,null).status()).isEqualTo(403);
  assertThat(send(other.expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlements/"+r.fixture().payment()+"/payouts",null,null).status()).isEqualTo(403);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlements?size=101",null,null).status()).isEqualTo(400);
 }
 @Test void concurrentInternalReviewsCannotBothDecide() throws Exception {
  var r=financialFixture();internalProfile(r,0);var path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"race"));
  long second=newAdmin();var pool=Executors.newFixedThreadPool(2);
  try{
   var one=pool.submit(()->send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",Map.of("decision","APPROVED","expected_version",0,"reason_code","CHECKED"),null).status());
   var two=pool.submit(()->send(second,UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",Map.of("decision","REJECTED","expected_version",0,"reason_code","DECLINED"),null).status());
   assertThat(List.of(one.get(),two.get())).containsExactlyInAnyOrder(200,409);
  }finally{pool.shutdownNow();}
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_approvals WHERE settlement_review_id=?",Long.class,review)).isEqualTo(1);
 }

 @Test void internalPayoutUnknownUsesLookupAndNeverResends() throws Exception {
  var r=financialFixture();internalProfile(r,0);fakePayout.reset();
  finance.submitFunction=c->finance.evidence(c,FinancialGateway.State.UNKNOWN);
  var path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"internal-payout"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",Map.of("decision","APPROVED","expected_version",0,"reason_code","INTERNAL_REVIEW"),null).status()).isEqualTo(200);
  String reservePath=path+"/"+review+"/payout-reservations";
  long payout=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,reservePath,null,null));
  assertThat(id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,reservePath,null,null))).isEqualTo(payout);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_payouts WHERE review_id=?",Integer.class,review)).isZero();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE payment_id=? AND kind='PAYOUT'",Integer.class,r.fixture().payment())).isEqualTo(1);
  var result=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/executions",null,null);
  assertThat(result.status()).isEqualTo(200);assertThat(result.data().path("state").asText()).isEqualTo("UNKNOWN");
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/executions",null,null).status()).isEqualTo(200);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/cancellations",null,null).status()).isEqualTo(409);
  finance.lookupFunction=c->finance.evidence(c,FinancialGateway.State.SUCCEEDED);
  var restored=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/reconciliations",null,null);
  assertThat(restored.status()).isEqualTo(200);assertThat(restored.data().path("state").asText()).isEqualTo("SUCCEEDED");
  assertThat(restored.data().path("real_transfer_confirmed").asBoolean()).isFalse();
  assertThat(fakePayout.requests).hasValue(0);assertThat(fakePayout.lookups).hasValue(0);assertThat(finance.submits).hasValue(1);assertThat(finance.lookups).hasValue(1);
  assertThat(balance(r).path("paid").decimalValue()).isEqualByComparingTo("900");journalBalanced(r);
 }
 @Test void internalPayoutAccountChangeBlocksDispatchAndCanReleaseReservation() throws Exception {
  var r=financialFixture();internalProfile(r,0);fakePayout.reset();var path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"stale-account"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",Map.of("decision","APPROVED","expected_version",0,"reason_code","CHECKED"),null).status()).isEqualTo(200);
  long payout=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/payout-reservations",null,null));account(r.fixture());
  var blocked=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/executions",null,null);
  assertThat(blocked.status()).isEqualTo(200);assertThat(blocked.data().path("financial_operation_state").asText()).isEqualTo("BLOCKED");
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("0");assertThat(fakePayout.requests).hasValue(0);journalBalanced(r);
 }

 @Test void internalTaxDraftsValidateTotalsStayOnPolicyHoldAndPreserveOriginal() throws Exception {
  var r=financialFixture();long supplier=party(r,"PLATFORM",null),recipient=party(r,"EXPERT",r.fixture().expert());finance.reset();finance.enabled=false;
  var body=new HashMap<String,Object>(Map.of("kind","PLATFORM_TO_EXPERT","supplier_snapshot_id",supplier,"recipient_snapshot_id",recipient,"taxation","TAXABLE","write_date","2026-01-01","supply",90,"vat",10,"total",100,"items",List.of(Map.of("item_code","PLATFORM_SERVICE","supply",90,"vat",10))));
  String path="/admin/payments/"+r.fixture().payment()+"/tax-documents";
  var created=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,body,"tax-local");long document=id(created);
  assertThat(created.data().path("state").asText()).isEqualTo("POLICY_HOLD");assertThat(created.data().path("legally_issued").asBoolean()).isFalse();
  assertThat(id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,body,"tax-local"))).isEqualTo(document);
  var reviewed=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+document+"/reviews",Map.of("approve",true,"expected_version",0,"reason_code","TAX_REVIEW_PENDING"),null);
  assertThat(reviewed.status()).isEqualTo(200);assertThat(reviewed.data().path("issuance_executable").asBoolean()).isFalse();
  body.put("original_document_id",document);body.put("modification","CANCELLATION_OF_CONTRACT");body.put("supply",-90);body.put("vat",-10);body.put("total",-100);body.put("items",List.of(Map.of("item_code","CANCELLATION","supply",-90,"vat",-10)));
  var correction=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,body,"correction");assertThat(correction.status()).isEqualTo(200);
  assertThat(correction.data().path("original_document_id").asLong()).isEqualTo(document);
  var original=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents/"+document,null,null);
  assertThat(original.status()).isEqualTo(200);
  assertThat(original.data().path("total").decimalValue()).isEqualByComparingTo("100");assertThat(original.data().path("nts_state").asText()).isEqualTo("NOT_SENT");
  assertThat(finance.submits).hasValue(0);assertThat(finance.lookups).hasValue(0);
 }
 @Test void adminTaxDocumentSearchFiltersEncryptedPartySnapshotsAndPaginates() throws Exception {
  var r=financialFixture();
  long platform=party(r,"PLATFORM",null,"1111111119","CAPDI Platform Entity");
  long expert=party(r,"EXPERT",r.fixture().expert(),"2222222227","Distinct Consulting Expert");
  long client=party(r,"CLIENT",r.fixture().client(),"3333333336","Distinct Client Entity");
  String path="/admin/payments/"+r.fixture().payment()+"/tax-documents";
  var platformBody=Map.of("kind","PLATFORM_TO_EXPERT","supplier_snapshot_id",platform,"recipient_snapshot_id",expert,
   "taxation","TAXABLE","write_date","2026-01-05","supply",90,"vat",10,"total",100,
   "items",List.of(Map.of("item_code","PLATFORM_SERVICE","supply",90,"vat",10)));
  var expertBody=Map.of("kind","EXPERT_TO_CLIENT","supplier_snapshot_id",expert,"recipient_snapshot_id",client,
   "taxation","TAXABLE","write_date","2026-01-06","supply",900,"vat",100,"total",1000,
   "items",List.of(Map.of("item_code","DIAGNOSTIC_SERVICE","supply",900,"vat",100)));
  long platformDoc=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,platformBody,"admin-list-platform"));
  long expertDoc=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,expertBody,"admin-list-expert"));

  var all=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents?paymentId="+r.fixture().payment()+"&page=0&size=1",null,null);
  assertThat(all.status()).isEqualTo(200);assertThat(all.data().path("totalElements").asLong()).isEqualTo(2);
  assertThat(all.data().path("content").get(0).path("supplier").path("name").asText()).as("admin tax party projection: %s",all.body()).isNotBlank();
  assertThat(all.data().path("content")).hasSize(1);
  var pageTwo=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents?paymentId="+r.fixture().payment()+"&page=1&size=1",null,null);
  assertThat(pageTwo.data().path("totalElements").asLong()).isEqualTo(2);assertThat(pageTwo.data().path("content")).hasSize(1);

  var byKind=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents?kind=PLATFORM_TO_EXPERT&state=POLICY_HOLD&paymentId="+r.fixture().payment()+"&writeDateFrom=2026-01-05&writeDateTo=2026-01-05",null,null);
  assertThat(byKind.data().path("totalElements").asLong()).isEqualTo(1);
  assertThat(byKind.data().path("content").get(0).path("tax_document_id").asLong()).isEqualTo(platformDoc);

  var byName=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents?businessQuery=Consulting&paymentId="+r.fixture().payment(),null,null);
  assertThat(byName.data().path("totalElements").asLong()).as("encrypted business-name search response: %s",byName.body()).isEqualTo(2);
  var platformItem=byName.data().path("content").findValues("tax_document_id").stream().mapToLong(JsonNode::asLong).anyMatch(x->x==platformDoc);
  assertThat(platformItem).isTrue();
  var byBrn=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents?businessQuery=111-111-1119&paymentId="+r.fixture().payment(),null,null);
  assertThat(byBrn.data().path("totalElements").asLong()).isEqualTo(1);
  var mapped=byBrn.data().path("content").get(0);
  assertThat(mapped.path("tax_document_id").asLong()).isEqualTo(platformDoc);
  assertThat(mapped.path("supplier").path("name").asText()).isEqualTo("CAPDI Platform Entity");
  assertThat(mapped.path("recipient").path("name").asText()).isEqualTo("Distinct Consulting Expert");
  assertThat(mapped.path("supplier").path("business_registration_number").asText()).isEqualTo("1111111119");
  assertThat(mapped.path("recipient").path("business_registration_number").asText()).isEqualTo("2222222227");
  assertThat(mapped.path("issuance_executable").asBoolean()).isFalse();
  var empty=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents?businessQuery=NoSuchSyntheticParty&paymentId="+r.fixture().payment(),null,null);
  assertThat(empty.status()).isEqualTo(200);assertThat(empty.data().path("totalElements").asLong()).isZero();assertThat(empty.data().path("content")).isEmpty();
  assertThat(send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/admin/tax-documents",null,null).status()).isEqualTo(403);
  assertThat(send(null,null,HttpMethod.GET,"/admin/tax-documents",null,null).status()).isEqualTo(401);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents?page=0&size=101",null,null).status()).isEqualTo(400);
 }
 @Test void internalTaxDraftRejectsInvalidTotalsAndExpertAccess() throws Exception {
  var r=financialFixture();long supplier=party(r,"PLATFORM",null),recipient=party(r,"EXPERT",r.fixture().expert());
  var body=Map.of("kind","PLATFORM_TO_EXPERT","supplier_snapshot_id",supplier,"recipient_snapshot_id",recipient,"taxation","TAXABLE","write_date","2026-01-01","supply",90,"vat",10,"total",101,"items",List.of(Map.of("item_code","SERVICE","supply",90,"vat",10)));
  String path="/admin/payments/"+r.fixture().payment()+"/tax-documents";
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,body,"bad-total").status()).isEqualTo(400);
  assertThat(send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.POST,path,body,"expert").status()).isEqualTo(403);
 }
 @Test void refundReviewIsLocalButProviderExecutionRemainsBlocked() throws Exception {
  var r=financialFixture();finance.reset();finance.enabled=false;
  long refund=id(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.POST,"/payments/"+r.fixture().payment()+"/refunds",Map.of("amount",100),"local-refund"));
  var response=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+refund+"/decisions",Map.of("decision","APPROVED","expected_refund_version",0,"reason_code","LOCAL_REVIEW"),null);
  long approval=id(response);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/refunds/"+refund+"/attempts",Map.of("approval_id",approval),"blocked-execution").status()).isEqualTo(503);
  assertThat(finance.submits).hasValue(0);assertThat(balance(r).path("refunded").decimalValue()).isEqualByComparingTo("0");
 }

 @Test void internalPayoutThenRefundCreatesRecoveryWithoutChangingGross() throws Exception {
  var r=financialFixture();internalProfile(r,0);fakePayout.reset();var path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"pay-then-refund"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",Map.of("decision","APPROVED","expected_version",0,"reason_code","CHECKED"),null).status()).isEqualTo(200);
  long payout=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/payout-reservations",null,null));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/executions",null,null).status()).isEqualTo(200);
  long refund=refund(r,300,"after-payout");assertThat(execute(r.admin(),refund).data().path("state").asText()).isEqualTo("SUCCEEDED");
  assertThat(balance(r).path("gross").decimalValue()).isEqualByComparingTo("1000");
  assertThat(balance(r).path("recoverable").decimalValue()).isEqualByComparingTo("270");
  assertThat(balance(r).path("held").asBoolean()).isTrue();journalBalanced(r);
 }
 @Test void internalPayoutReservationRaceKeepsOneReservation() throws Exception {
  var r=financialFixture();internalProfile(r,0);fakePayout.reset();var path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"reserve-race"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",Map.of("decision","APPROVED","expected_version",0,"reason_code","CHECKED"),null).status()).isEqualTo(200);
  var pool=Executors.newFixedThreadPool(2);long second=newAdmin();String endpoint=path+"/"+review+"/payout-reservations";
  try{
   var one=pool.submit(()->send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,endpoint,null,null));
   var two=pool.submit(()->send(second,UserTypeEnum.ADMIN,HttpMethod.POST,endpoint,null,null));
   var first=one.get();var last=two.get();assertThat(first.status()).isEqualTo(200);assertThat(last.status()).isEqualTo(200);assertThat(first.data().path("id").asLong()).isEqualTo(last.data().path("id").asLong());
  }finally{pool.shutdownNow();}
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("900");assertThat(fakePayout.requests).hasValue(0);journalBalanced(r);
 }

 long reservedInternal(Ready r,String key) throws Exception {
  internalProfile(r,0);fakePayout.reset();String path="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),key));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/decisions",Map.of("decision","APPROVED","expected_version",0,"reason_code","CHECKED"),null).status()).isEqualTo(200);
  return id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path+"/"+review+"/payout-reservations",null,null));
 }
 @Test void internalPayoutRejectsWrongAmountWithoutReleasingReservation() throws Exception {
  var r=financialFixture();long payout=reservedInternal(r,"wrong-amount");finance.submitFunction=c->new FinancialGateway.Evidence(c.reference(),"synthetic-payout",FinancialGateway.State.SUCCEEDED,BigDecimal.ONE,"KRW",false,false,FinancialGateway.NtsState.NOT_SENT,FinancialGateway.BankState.UNVERIFIED);
  var result=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/executions",null,null);
  assertThat(result.status()).isEqualTo(200);assertThat(result.data().path("state").asText()).isEqualTo("UNKNOWN");
  assertThat(balance(r).path("reserved").decimalValue()).isEqualByComparingTo("900");assertThat(balance(r).path("paid").decimalValue()).isEqualByComparingTo("0");journalBalanced(r);
 }
 @Test void internalPayoutRejectsProviderIdentityChangeBeforeAnyRequest() throws Exception {
  var r=financialFixture();long payout=reservedInternal(r,"provider-change");finance.providerIdentity=new FinancialGateway.Identity("OTHER_PROVIDER","synthetic-merchant","synthetic-store","TEST");
  var blocked=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/executions",null,null);
  assertThat(blocked.status()).isEqualTo(200);assertThat(blocked.data().path("financial_operation_state").asText()).isEqualTo("BLOCKED");
  assertThat(fakePayout.requests).hasValue(0);assertThat(finance.submits).hasValue(0);
 }
 record TaxFlow(Ready ready,long document,Map<String,Object> body){}
 TaxFlow taxFlow() throws Exception {
  var r=financialFixture();internalProfile(r,0);taxAuthorized.set(true);
  long supplier=party(r,"PLATFORM",null),recipient=party(r,"EXPERT",r.fixture().expert());
  var body=new HashMap<String,Object>(Map.of("kind","PLATFORM_TO_EXPERT","supplier_snapshot_id",supplier,"recipient_snapshot_id",recipient,"taxation","TAXABLE","write_date","2026-01-01","supply",90,"vat",10,"total",100,"items",List.of(Map.of("item_code","SERVICE","supply",90,"vat",10))));
  long doc=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/tax-documents",body,"completion-tax"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+doc+"/reviews",Map.of("approve",true,"expected_version",0,"reason_code","SYNTHETIC_TAX_REVIEW"),null).data().path("state").asText()).isEqualTo("APPROVED");
  return new TaxFlow(r,doc,body);
 }
 Reply taxPrepare(TaxFlow f,String key) throws Exception {return send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+f.document()+"/execution-requests",Map.of("expected_version",1),key);}
 Reply taxExecute(TaxFlow f,long id,boolean lookup) throws Exception {return send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-document-executions/"+id+(lookup?"/reconciliations":"/executions"),null,null);}
 @Test void taxTimeoutRecoversThroughCanonicalOperationLookupOnlyAndNtsIsIndependent() throws Exception {
  var f=taxFlow();long execution=id(taxPrepare(f,"issue-once"));finance.submitFunction=c->{throw new IllegalStateException("synthetic timeout");};
  assertThat(taxExecute(f,execution,false).data().path("state").asText()).isEqualTo("UNKNOWN");
  var repeated=taxExecute(f,execution,false);assertThat(repeated.status()).isEqualTo(200);
  assertThat(repeated.data().path("state").asText()).isEqualTo("UNKNOWN");assertThat(finance.submits).hasValue(1);
  finance.lookupFunction=c->new FinancialGateway.Evidence(c.reference(),"synthetic-tax-"+c.reference(),FinancialGateway.State.SUCCEEDED,
    c.payload().path("amount").decimalValue(),"KRW",false,false,FinancialGateway.NtsState.FAILED);
  var issued=taxExecute(f,execution,true);assertThat(issued.status()).isEqualTo(200);
  assertThat(issued.data().path("state").asText()).isEqualTo("ISSUED");assertThat(issued.data().path("nts_state").asText()).isEqualTo("FAILED");
  var documentView=send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents/"+f.document(),null,null);
  assertThat(documentView.data().path("financial_invoice_id").asLong()).isEqualTo(issued.data().path("invoice_id").asLong());
  assertThat(documentView.data().path("external_document_id").asText()).startsWith("synthetic-tax-");
  assertThat(documentView.data().path("failure_code").isNull()).isTrue();
  assertThat(documentView.data().path("legally_issued").asBoolean()).isFalse();
  assertThat(documentView.data().path("taxation").asText()).isEqualTo("TAXABLE");
  assertThat(issued.data().path("test_issuance").asBoolean()).isTrue();assertThat(issued.data().path("legally_issued").asBoolean()).isFalse();
  finance.lookupFunction=c->new FinancialGateway.Evidence(c.reference(),"synthetic-tax-"+c.reference(),FinancialGateway.State.SUCCEEDED,
    c.payload().path("amount").decimalValue(),"KRW",false,false,FinancialGateway.NtsState.SUCCEEDED);
  assertThat(taxExecute(f,execution,true).data().path("nts_state").asText()).isEqualTo("SUCCEEDED");
  assertThat(finance.submits).hasValue(1);assertThat(finance.lookups).hasValue(2);assertThat(fakeTax.requests).hasValue(0);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE kind='TAX_INVOICE' AND payment_id=?",Integer.class,f.ready().fixture().payment())).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_tax_executions WHERE financial_operation_id IS NOT NULL AND document_id=?",Integer.class,f.document())).isEqualTo(1);
  var events=send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-document-executions/"+execution+"/events",null,null);
  assertThat(events.status()).isEqualTo(200);assertThat(events.data().size()).isGreaterThanOrEqualTo(1);
  assertThat(events.data().toString()).doesNotContain("supplierJson","1234567891","lease","snapshot_hash");
 }
 @Test void productionIssuanceEvidenceIsIndependentFromNtsDeliveryState() throws Exception {
  var f=taxFlow();
  // The fake provider identity is synthetic; this exercises response mapping only.
  finance.providerIdentity=new FinancialGateway.Identity("SYNTHETIC_PRODUCTION","synthetic-merchant","synthetic-store","PRODUCTION");
  long execution=id(taxPrepare(f,"production-issued-nts-failed"));
  finance.submitFunction=c->new FinancialGateway.Evidence(c.reference(),"synthetic-production-tax-"+c.reference(),
    FinancialGateway.State.SUCCEEDED,c.payload().path("amount").decimalValue(),"KRW",false,false,FinancialGateway.NtsState.FAILED);

  var observed=taxExecute(f,execution,false);
  assertThat(observed.data().path("state").asText()).isEqualTo("ISSUED");
  assertThat(observed.data().path("nts_state").asText()).isEqualTo("FAILED");
  assertThat(observed.data().path("legally_issued").asBoolean()).isTrue();
  assertThat(send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents/"+f.document(),null,null)
    .data().path("legally_issued").asBoolean()).isTrue();
 }
 @Test void canonicalInvoiceCannotBeIssuedByBothOldAndNewApis() throws Exception {
  var f=taxFlow();var first=taxPrepare(f,"canonical");long execution=id(first);
  assertThat(id(taxPrepare(f,"canonical"))).isEqualTo(execution);assertThat(taxPrepare(f,"different").status()).isEqualTo(409);
  long invoice=first.data().path("invoice_id").asLong();
  finance.enabled=false;
  var legacyCall=send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/financial-tax-invoices/"+invoice+"/attempts",null,"legacy-bypass");
  assertThat(legacyCall.status()).isEqualTo(200);assertThat(legacyCall.data().path("id").asLong()).isEqualTo(first.data().path("financial_operation_id").asLong());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_tax_invoices WHERE payment_id=?",Integer.class,f.ready().fixture().payment())).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE kind='TAX_INVOICE' AND invoice_id=?",Integer.class,invoice)).isEqualTo(1);
  assertThat(fakeTax.requests).hasValue(0);assertThat(finance.submits).hasValue(0);
 }
 @Test void taxIssuancePolicyRemainsClosedUntilExplicitlyReviewed() throws Exception {
  var f=taxFlow();taxAuthorized.set(false);
  assertThat(taxPrepare(f,"policy-closed").status()).isEqualTo(503);
  assertThat(fakeTax.requests).hasValue(0);
 }
 @Test void disabledTaxProviderKeepsApprovedDocumentPendingWithoutCreatingOperation() throws Exception {
  var f=taxFlow();finance.enabled=false;var prepared=taxPrepare(f,"provider-disabled");
  assertThat(prepared.status()).isEqualTo(200);assertThat(prepared.data().path("financial_operation_id").isNull()).isTrue();
  assertThat(prepared.data().path("canonical_state").asText()).isEqualTo("PENDING_EXTERNAL_PROVIDER");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE kind='TAX_INVOICE' AND payment_id=?",Integer.class,f.ready().fixture().payment())).isZero();
  assertThat(taxExecute(f,prepared.data().path("id").asLong(),false).status()).isEqualTo(200);
  assertThat(finance.submits).hasValue(0);assertThat(finance.lookups).hasValue(0);assertThat(fakeTax.requests).hasValue(0);
 }
 @Test void correctionIssuancePreservesOriginalAndDeduplicatesCancellation() throws Exception {
  var f=taxFlow();long original=id(taxPrepare(f,"original"));assertThat(taxExecute(f,original,false).data().path("state").asText()).isEqualTo("ISSUED");
  var body=new HashMap<>(f.body());body.put("original_document_id",f.document());body.put("modification","CANCELLATION_OF_CONTRACT");body.put("supply",-90);body.put("vat",-10);body.put("total",-100);body.put("items",List.of(Map.of("item_code","CANCELLATION","supply",-90,"vat",-10)));
  String path="/admin/payments/"+f.ready().fixture().payment()+"/tax-documents";
  long doc=id(send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,body,"correct-once"));
  assertThat(send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+doc+"/reviews",Map.of("approve",true,"expected_version",0,"reason_code","CORRECTION_REVIEW"),null).status()).isEqualTo(200);
  var corrected=new TaxFlow(f.ready(),doc,body);long execution=id(taxPrepare(corrected,"correction-issue"));assertThat(taxExecute(corrected,execution,false).data().path("state").asText()).isEqualTo("ISSUED");
  long duplicate=id(send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,body,"different-correction-draft"));
  assertThat(send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+duplicate+"/reviews",Map.of("approve",true,"expected_version",0,"reason_code","REVIEW"),null).status()).isEqualTo(200);
  assertThat(taxPrepare(new TaxFlow(f.ready(),duplicate,body),"duplicate-cancel").status()).isEqualTo(409);
  var originalDoc=send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents/"+f.document(),null,null);
  assertThat(originalDoc.data().path("total").decimalValue()).isEqualByComparingTo("100");assertThat(originalDoc.data().path("legally_issued").asBoolean()).isFalse();
 }
 @Test void refundInvalidatesApprovalAndCreatesSeparateDraftRevision() throws Exception {
  var f=taxFlow();long op=refund(f.ready(),300,"refund-before-issue");assertThat(execute(f.ready().admin(),op).data().path("state").asText()).isEqualTo("SUCCEEDED");
  var stale=send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents/"+f.document(),null,null);
  assertThat(stale.data().path("snapshot_current").asBoolean()).isFalse();assertThat(taxPrepare(f,"stale").status()).isEqualTo(409);
  var changed=new HashMap<>(f.body());changed.put("supply",63);changed.put("vat",7);changed.put("total",70);changed.put("items",List.of(Map.of("item_code","SERVICE","supply",63,"vat",7)));
  long revised=id(send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+f.document()+"/revisions",Map.of("expected_version",1,"draft",changed),"revised"));
  assertThat(send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents/"+f.document(),null,null).data().path("total").decimalValue()).isEqualByComparingTo("100");
  assertThat(send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+revised+"/reviews",Map.of("approve",true,"expected_version",0,"reason_code","REFUND_REVIEW"),null).data().path("state").asText()).isEqualTo("APPROVED");
  assertThat(taxPrepare(new TaxFlow(f.ready(),revised,changed),"new-snapshot").status()).isEqualTo(200);journalBalanced(f.ready());
 }
 @Test void processDeathAfterCanonicalSubmissionIsRecoveredByLookupWithoutReissue() throws Exception {
  var f=taxFlow();long execution=id(taxPrepare(f,"crash"));Long operation=taxPersistence.canonicalOperationId(f.ready().admin(),execution);
  var run=persistenceFinance.claimAdmin(f.ready().admin(),operation,false);finance.submit(run.command());
  int lookupsBefore=finance.lookups.get();finance.lookupFunction=c->finance.evidence(c,FinancialGateway.State.SUCCEEDED);((MutableClock)clock).advance(46);assertThat(taxExecution.runDue()).isGreaterThanOrEqualTo(1);
  var restored=send(f.ready().admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-document-executions/"+execution,null,null);
  assertThat(restored.data().path("state").asText()).isEqualTo("ISSUED");assertThat(finance.submits).hasValue(1);assertThat(finance.lookups.get()).isGreaterThan(lookupsBefore);assertThat(fakeTax.requests).hasValue(0);
 }
 @Test void taxAmountMismatchIsUnknownAndCannotBeRetriedAsIssuance() throws Exception {
  var f=taxFlow();long execution=id(taxPrepare(f,"wrong-evidence"));finance.submitFunction=c->new FinancialGateway.Evidence(c.reference(),"synthetic-tax-"+c.reference(),FinancialGateway.State.SUCCEEDED,BigDecimal.ONE,"KRW",false,false,FinancialGateway.NtsState.SUCCEEDED);
  assertThat(taxExecute(f,execution,false).data().path("state").asText()).isEqualTo("UNKNOWN");
  var repeated=taxExecute(f,execution,false);assertThat(repeated.status()).isEqualTo(200);
  assertThat(repeated.data().path("state").asText()).isEqualTo("UNKNOWN");assertThat(finance.submits).hasValue(1);
  finance.lookupFunction=c->finance.evidence(c,FinancialGateway.State.SUCCEEDED);
  assertThat(taxExecute(f,execution,true).data().path("state").asText()).isEqualTo("ISSUED");assertThat(finance.submits).hasValue(1);assertThat(fakeTax.requests).hasValue(0);
 }
 @Test void profileReviewChangeInvalidatesPriorSettlementAndTaxApprovals() throws Exception {
  var f=taxFlow();var r=f.ready();long profile=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlement-profiles",null,null).data().get(0).path("id").asLong();
  var history=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-profiles/"+profile+"/reviews",null,null);
  long previous=history.data().get(0).path("id").asLong();
  String settlementPath="/admin/payments/"+r.fixture().payment()+"/settlement-reviews";
  long review=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,settlementPath,Map.of("balance_version",balance(r).path("version").asLong(),"profile_revision",1),"source-review"));
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,settlementPath+"/"+review+"/decisions",Map.of("decision","APPROVED","expected_version",0,"reason_code","REVIEW"),null).status()).isEqualTo(200);
  var held=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/settlement-profiles/"+profile+"/reviews",Map.of("profile_revision",1,"expected_review_id",previous,"decision","ON_HOLD","documents","MISSING","reason_code","NEW_DOCUMENT_REQUIRED"),"hold-profile");
  assertThat(held.status()).isEqualTo(200);assertThat(taxPrepare(f,"held-documents").status()).isEqualTo(409);
  var stale=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,settlementPath,null,null);assertThat(stale.data().get(0).path("snapshot_current").asBoolean()).isFalse();
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,settlementPath+"/"+review+"/payout-reservations",null,null).status()).isEqualTo(409);
  assertThat(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/expert/me/settlement-profiles/"+profile+"/reviews",null,null).status()).isEqualTo(403);
 }
 @Test void profileReviewIsIdempotentAndCompetingAdminsUseExpectedReview() throws Exception {
  var r=financialFixture();internalProfile(r,0);long profile=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlement-profiles",null,null).data().get(0).path("id").asLong();
  long previous=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-profiles/"+profile+"/reviews",null,null).data().get(0).path("id").asLong();String path="/admin/settlement-profiles/"+profile+"/reviews";
  var body=Map.of("profile_revision",1,"expected_review_id",previous,"decision","APPROVED","documents","ACCEPTED","reason_code","REVIEW");
  var pool=Executors.newFixedThreadPool(2);long second=newAdmin();
  try{var one=pool.submit(()->send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,path,body,"review-one").status());var two=pool.submit(()->send(second,UserTypeEnum.ADMIN,HttpMethod.POST,path,body,"review-two").status());assertThat(List.of(one.get(),two.get())).containsExactlyInAnyOrder(200,409);}finally{pool.shutdownNow();}
  var other=order(PaymentMethod.CARD);assertThat(send(other.expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/settlement-profiles/"+profile+"/reviews",null,null).status()).isEqualTo(403);
 }
 @Test void recoveryWorkersOnlyLookupAndAppendOneClaimPerPayout() throws Exception {
  var r=financialFixture();long payout=reservedInternal(r,"worker-payout");finance.submitFunction=c->finance.evidence(c,FinancialGateway.State.UNKNOWN);
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/internal-payouts/"+payout+"/executions",null,null).status()).isEqualTo(200);
  finance.lookupFunction=c->finance.evidence(c,FinancialGateway.State.SUCCEEDED);((MutableClock)clock).advance(31);var pool=Executors.newFixedThreadPool(2);
  try{var a=pool.submit(()->workflow.runDue());var b=pool.submit(()->workflow.runDue());a.get();b.get();}finally{pool.shutdownNow();}
  long operation=jdbc.queryForObject("SELECT operation_id FROM payout_compatibility_links WHERE id=?",Long.class,payout);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operation_audits WHERE operation_id=? AND action='LOOKUP_CLAIM'",Integer.class,operation)).isEqualTo(1);
  assertThat(fakePayout.requests).hasValue(0);assertThat(finance.submits).hasValue(1);assertThat(balance(r).path("paid").decimalValue()).isEqualByComparingTo("900");journalBalanced(r);
  var log=send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/internal-payouts/"+payout+"/events",null,null);assertThat(log.status()).isEqualTo(200);assertThat(log.data().size()).isGreaterThanOrEqualTo(5);
 }
 @Test void concurrentTaxExecutionRequestsCreateOneCanonicalInvoice() throws Exception {
  var f=taxFlow();var pool=Executors.newFixedThreadPool(2);
  try{var a=pool.submit(()->taxPrepare(f,"race-tax"));var b=pool.submit(()->taxPrepare(f,"race-tax"));var one=a.get();var two=b.get();assertThat(one.status()).isEqualTo(200);assertThat(two.status()).isEqualTo(200);assertThat(one.data().path("id").asLong()).isEqualTo(two.data().path("id").asLong());}finally{pool.shutdownNow();}
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_tax_invoices WHERE payment_id=?",Integer.class,f.ready().fixture().payment())).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_tax_executions WHERE document_id=?",Integer.class,f.document())).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE kind='TAX_INVOICE' AND payment_id=?",Integer.class,f.ready().fixture().payment())).isEqualTo(1);
 }

 @Test void legacyInvoiceDraftPathLinksToInternalDocumentAndCanonicalExecution() throws Exception {
  var f=taxFlow();var r=f.ready();
  long settlement=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+r.fixture().payment()+"/settlement-drafts",null,null));
  long draft=id(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/settlement-drafts/"+settlement+"/tax-invoice-drafts",Map.of("kind","PLATFORM_TO_EXPERT"),"legacy-first"));
  var body=Map.of("supplier_snapshot_id",f.body().get("supplier_snapshot_id"),"recipient_snapshot_id",f.body().get("recipient_snapshot_id"),"supply",90,"vat",10,"taxation","TAXABLE","write_date","2026-01-01");
  assertThat(send(r.admin(),UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-invoice-drafts/"+draft+"/invoices",body,null).status()).isEqualTo(200);
  var linked=taxPrepare(f,"new-bypass");assertThat(linked.status()).isEqualTo(200);
  assertThat(jdbc.queryForObject("SELECT internal_document_id FROM financial_tax_invoices WHERE id=?",Long.class,linked.data().path("invoice_id").asLong())).isEqualTo(f.document());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE kind='TAX_INVOICE' AND payment_id=?",Integer.class,r.fixture().payment())).isEqualTo(1);assertThat(fakeTax.requests).hasValue(0);
 }
 @Test void taxExecutionAndAuditEndpointsRejectWrongRoles() throws Exception {
  var f=taxFlow();long execution=id(taxPrepare(f,"secure-execution"));var r=f.ready();
  assertThat(send(r.fixture().client(),UserTypeEnum.CLIENT,HttpMethod.GET,"/admin/tax-document-executions/"+execution,null,null).status()).isEqualTo(403);
  assertThat(send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/admin/tax-document-executions/"+execution+"/executions",null,null).status()).isEqualTo(403);
  assertThat(send(r.fixture().client(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-document-executions/"+execution+"/events",null,null).status()).isEqualTo(403);
  assertThat(fakeTax.requests).hasValue(0);
 }

 @Test void membershipPlansAndDiagnosisSettlementRemainIndependentInMySql() throws Exception {
  var r=financialFixture();
  assertThat(jdbc.queryForObject("SELECT membership_grade FROM expert_profiles WHERE user_id=?",String.class,r.fixture().expert())).isEqualTo("BUSINESS");
  String verification=jdbc.queryForObject("SELECT verification_status FROM expert_profiles WHERE user_id=?",String.class,r.fixture().expert());
  jdbc.update("INSERT INTO subscription_plans(grade,plan_version,amount,currency,period_months,is_active,created_at) VALUES('PREMIUM',1,24000,'KRW',1,TRUE,NOW())");
  jdbc.update("UPDATE expert_profiles SET membership_grade='PREMIUM' WHERE user_id=?",r.fixture().expert());
  var plans=send(r.fixture().expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/subscription-plans",null,null);
  assertThat(plans.status()).isEqualTo(200);assertThat(plans.data().isArray()).isTrue();
  assertThat(plans.data()).anySatisfy(plan->assertThat(plan.path("amount").decimalValue()).isEqualByComparingTo("24000"));
  assertThat(jdbc.queryForObject("SELECT amount FROM payments WHERE id=?",BigDecimal.class,r.fixture().payment())).isEqualByComparingTo("1000");
  assertThat(balance(r).path("platform").decimalValue()).isEqualByComparingTo("100");assertThat(balance(r).path("expert").decimalValue()).isEqualByComparingTo("900");
  assertThat(jdbc.queryForObject("SELECT verification_status FROM expert_profiles WHERE user_id=?",String.class,r.fixture().expert())).isEqualTo(verification);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM subscription_payments WHERE expert_user_id=?",Integer.class,r.fixture().expert())).isZero();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE payment_id=?",Integer.class,r.fixture().payment())).isEqualTo(1);
  journalBalanced(r);assertThat(finance.submits).hasValue(0);
 }

 @Test void financialUserJourneyConnectsAnnouncementPaymentSettlementTaxRefundAndDisabledPayout() throws Exception {
  // Real HTTP controllers + isolated MySQL; every external boundary is a test Fake.
  Fixture f=userJourneyOrder();
  long attempt=ready(f);
  assertThat(confirm(f,attempt,"user-journey-paid").status()).isEqualTo(200);
  assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE id=?",String.class,f.payment())).isEqualTo("PAID");
  assertThat(jdbc.queryForObject("SELECT status FROM payment_attempts WHERE id=?",String.class,attempt)).isEqualTo("SUCCEEDED");

  long admin=newAdmin();
  var adminList=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments?paymentId="+f.payment()+"&page=0&size=10",null,null);
  assertThat(adminList.status()).isEqualTo(200);
  assertThat(adminList.data().path("content").findValues("payment_id")).anySatisfy(n->assertThat(n.asLong()).isEqualTo(f.payment()));
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+f.payment(),null,null).status()).isEqualTo(200);

  // Complete the service milestone and create the canonical 10:90 balance.
  completeService(f);
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/settlements",null,null).status()).isEqualTo(200);
  JsonNode settlement=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/payments/"+f.payment()+"/settlement",null,null).data();
  assertThat(settlement.path("platform").decimalValue()).isEqualByComparingTo("100");
  assertThat(settlement.path("expert").decimalValue()).isEqualByComparingTo("900");
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlements?page=0&size=10",null,null).status()).isEqualTo(200);

  // Synthetic identity and partner enrollment are required by the existing payout approval rules.
  Long businessInfoId=new TransactionTemplate(manager).execute(tx->{
   var profile=profiles.findByUserId(f.expert()).orElseThrow();
   var file=expertFiles.saveAndFlush(ExpertFile.builder().expertProfile(profile).originalName("synthetic.pdf").storedName("synthetic.pdf")
     .filePath(uploads.resolve(UUID.randomUUID()+".pdf").toString()).fileSize(10L).mimeType(MimeTypeEnum.PDF).fileType(FileTypeEnum.BUSINESS_REGISTRATION).build());
   file.startOcr("synthetic",LocalDateTime.now());file.finishOcr("synthetic",OcrStatusEnum.SUCCEEDED,null);
   var info=businessInfos.saveAndFlush(BusinessRegistrationInfo.create(profile,file,"1234567891","Synthetic Person","Synthetic Company"));
   info.markConfirmed(file.getId(),file.getOcrRevision());return info.getId();
  });
  var seller=send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.PUT,"/expert/me/seller-draft",Map.of("business_registration_info_id",businessInfoId),null);
  long sellerId=id(seller),settlementAccount=account(f);
  long partnerOperation=id(send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/partner-enrollments",
    Map.of("account_id",settlementAccount,"expected_seller_version",seller.data().path("version").asLong()),"journey-partner"));
  assertThat(execute(admin,partnerOperation).data().path("state").asText()).isEqualTo("SUCCEEDED");
  finance.reset();
  Ready ready=new Ready(f,admin,sellerId,settlementAccount);

  finance.enabled=false;
  long payoutApproval=payoutApproval(ready,900);
  var payoutView=send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/payouts",
    Map.of("approval_id",payoutApproval),"journey-payout");
  assertThat(payoutView.status()).isEqualTo(200);
  assertThat(payoutView.data().path("execution_state").asText()).isEqualTo("PENDING_EXTERNAL_PROVIDER");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE kind='PAYOUT' AND payment_id=?",Integer.class,f.payment())).isZero();
  assertThat(finance.submits).hasValue(0);

  // Internal tax snapshots are synthetic test inputs; no legal VAT policy is asserted here.
  finance.enabled=true;taxAuthorized.set(true);internalProfile(ready,0);
  long expertSnapshot=party(ready,"EXPERT",f.expert(),"1234567891","Synthetic Expert Entity");
  long clientSnapshot=party(ready,"CLIENT",f.client(),"3333333336","Synthetic Client Entity");
  long platformSnapshot=party(ready,"PLATFORM",null,"1234567891","Synthetic Platform Entity");
  String taxPath="/admin/payments/"+f.payment()+"/tax-documents";
  List<Long> documents=new ArrayList<>();
  Map<String,Object> expertInvoice=Map.of("kind","EXPERT_TO_CLIENT","supplier_snapshot_id",expertSnapshot,"recipient_snapshot_id",clientSnapshot,
    "taxation","TAXABLE","write_date","2026-01-01","supply",900,"vat",100,"total",1000,
    "items",List.of(Map.of("item_code","DIAGNOSTIC_SERVICE","supply",900,"vat",100)));
  Map<String,Object> platformInvoice=Map.of("kind","PLATFORM_TO_EXPERT","supplier_snapshot_id",platformSnapshot,"recipient_snapshot_id",expertSnapshot,
    "taxation","TAXABLE","write_date","2026-01-01","supply",90,"vat",10,"total",100,
    "items",List.of(Map.of("item_code","PLATFORM_SERVICE","supply",90,"vat",10)));
  for (var docBody:List.of(expertInvoice,platformInvoice)) {
   long doc=id(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,taxPath,docBody,"journey-tax-"+documents.size()));documents.add(doc);
   assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+doc+"/reviews",
     Map.of("approve",true,"expected_version",0,"reason_code","SYNTHETIC_REVIEW"),null).status()).isEqualTo(200);
   long execution=id(send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-documents/"+doc+"/execution-requests",
     Map.of("expected_version",1),"journey-issue-"+doc));
   var issued=send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/tax-document-executions/"+execution+"/executions",null,null);
   assertThat(issued.status()).isEqualTo(200);
   assertThat(issued.data().path("state").asText()).isEqualTo("ISSUED");
   assertThat(issued.data().path("nts_state").asText()).isEqualTo("SUCCEEDED");
   assertThat(issued.data().path("legally_issued").asBoolean()).isFalse(); // test fake is not legal issuance
   var documentView=send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents/"+doc,null,null);
   assertThat(documentView.data().path("state").asText()).isEqualTo("APPROVED");
   assertThat(documentView.data().path("legally_issued").asBoolean()).isFalse();
  }
  assertThat(send(admin,UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/tax-documents?paymentId="+f.payment()+"&page=0&size=10",null,null)
    .data().path("totalElements").asInt()).isEqualTo(2);

  // A verified fake refund changes the balance to held; the stale payout approval cannot be reused.
  long refundOperation=refund(ready,100,"journey-refund");
  assertThat(execute(admin,refundOperation).data().path("state").asText()).isEqualTo("SUCCEEDED");
  assertThat(balance(ready).path("held").asBoolean()).isTrue();
  assertThat(balance(ready).path("refunded").decimalValue()).isEqualByComparingTo("100");
  var stalePayout=send(admin,UserTypeEnum.ADMIN,HttpMethod.POST,"/admin/payments/"+f.payment()+"/payouts",
    Map.of("approval_id",payoutApproval),"stale-after-refund");
  assertThat(stalePayout.status()).isIn(400,409,503);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE kind='PAYOUT' AND payment_id=?",Integer.class,f.payment()))
    .isLessThanOrEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_operations WHERE kind='TAX_INVOICE' AND payment_id=?",Integer.class,f.payment())).isEqualTo(2);
  assertThat(finance.submits).hasValue(3); // two synthetic invoice submissions and one synthetic refund only
  assertThat(fake.confirms).hasValue(1);

  // First charge, consent, due renewal, lookup-only UNKNOWN recovery, and cancellation.
  int planVersion=jdbc.queryForObject("SELECT COALESCE(MAX(plan_version),0)+1 FROM subscription_plans WHERE grade='PREMIUM'",Integer.class);
  jdbc.update("INSERT INTO subscription_plans(grade,plan_version,amount,currency,period_months,is_active,created_at) VALUES('PREMIUM',?,24000,'KRW',1,TRUE,NOW())",planVersion);
  long planId=jdbc.queryForObject("SELECT id FROM subscription_plans WHERE grade='PREMIUM' AND plan_version=?",Long.class,planVersion);
  var registration=send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/subscription-registration",Map.of("plan_id",planId),null);
  assertThat(registration.status()).as("subscription registration: %s",registration.body()).isEqualTo(200);
  String registrationId=registration.data().path("registration_id").asText();
  var firstCycle=send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.POST,"/expert/me/subscriptions",
    Map.of("plan_id",planId,"registration_id",registrationId,"registration_token","synthetic-token"),"subscription-first-cycle");
  assertThat(firstCycle.status()).as("subscription first cycle: %s",firstCycle.body()).isEqualTo(201);assertThat(firstCycle.data().path("status").asText()).isEqualTo("PAID");
  var consent=send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.PUT,"/expert/me/subscription/auto-renew",
    Map.of("enabled",true,"consented",true,"consent_version","synthetic-consent-v1"),null);
  assertThat(consent.status()).isEqualTo(200);assertThat(consent.data().path("auto_renew").asBoolean()).isTrue();
  long subscriptionId=consent.data().path("subscription_id").asLong();
  jdbc.update("UPDATE expert_subscriptions SET next_billing_at=DATE_SUB(UTC_TIMESTAMP(6), INTERVAL 1 DAY) WHERE id=?",subscriptionId);
  fakeSubscription.nextChargeOutcome=com.capdi.backend.domain.subscription.gateway.SubscriptionPgClient.Outcome.UNKNOWN;
  fakeSubscription.lookupOutcome=com.capdi.backend.domain.subscription.gateway.SubscriptionPgClient.Outcome.SUCCEEDED;
  assertThat(subscriptions.processDueRenewals(10)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT status FROM subscription_payments WHERE subscription_id=? AND cycle_number=2",String.class,subscriptionId)).isEqualTo("UNKNOWN");
  assertThat(subscriptions.processDueRenewals(10)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT status FROM subscription_payments WHERE subscription_id=? AND cycle_number=2",String.class,subscriptionId))
    .as("renewal recovery failure code=%s; charge=%s lookup=%s",
      jdbc.queryForObject("SELECT failure_code FROM subscription_payments WHERE subscription_id=? AND cycle_number=2",String.class,subscriptionId),
      fakeSubscription.chargeRequests.get(),fakeSubscription.lookups.get()).isEqualTo("PAID");
  assertThat(fakeSubscription.chargeRequests).hasValue(2);assertThat(fakeSubscription.lookups).hasValue(1);
  assertThat(send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.GET,"/expert/me/subscription",null,null).data().path("period_end").asText()).isNotBlank();
  assertThat(send(f.expert(),UserTypeEnum.EXPERT,HttpMethod.PUT,"/expert/me/subscription/auto-renew",Map.of("enabled",false),null)
    .data().path("auto_renew").asBoolean()).isFalse();
  jdbc.update("UPDATE expert_subscriptions SET next_billing_at=DATE_SUB(UTC_TIMESTAMP(6), INTERVAL 1 DAY) WHERE id=?",subscriptionId);
  assertThat(subscriptions.processDueRenewals(10)).isZero();assertThat(fakeSubscription.chargeRequests).hasValue(2);
 }

 static final class FakeSubscriptionPgClient implements com.capdi.backend.domain.subscription.gateway.SubscriptionPgClient {
  final java.util.concurrent.atomic.AtomicInteger chargeRequests=new java.util.concurrent.atomic.AtomicInteger(),lookups=new java.util.concurrent.atomic.AtomicInteger();
  volatile Outcome nextChargeOutcome=Outcome.SUCCEEDED,lookupOutcome=Outcome.SUCCEEDED;
  public String provider(){return "SYNTHETIC_SUBSCRIPTION";} public boolean available(){return true;}
  public Registration register(String token,String customer,String registration){return new Registration(Outcome.SUCCEEDED,customer,"synthetic-billing-key");}
  public Registration findRegistration(String customer,String registration){return new Registration(Outcome.SUCCEEDED,customer,"synthetic-billing-key");}
  public Charge charge(String key,String customer,String order,BigDecimal amount,String currency){chargeRequests.incrementAndGet();return result(nextChargeOutcome,customer,order,amount,currency);}
  public Charge findCharge(String customer,String order){lookups.incrementAndGet();return result(lookupOutcome,customer,order,new BigDecimal("24000"),"KRW");}
  private Charge result(Outcome outcome,String customer,String order,BigDecimal amount,String currency){
   return new Charge(outcome,customer,order,outcome==Outcome.SUCCEEDED?"synthetic-subscription-payment-"+order:null,
     amount,currency,outcome==Outcome.SUCCEEDED?Instant.now():null);
  }
  void reset(){chargeRequests.set(0);lookups.set(0);nextChargeOutcome=Outcome.SUCCEEDED;lookupOutcome=Outcome.SUCCEEDED;}
 }

    @Test void wholeWonMigrationRepairsOnlyUntouchedFractionalBalancesAndBalancesLedger() throws Exception {
        var eligible=simulationFixture(true,"14141414");
        var reviewed=simulationFixture(true,"151515");
        for(var f:List.of(eligible,reviewed)){
            long payment=f.order().payment();
            jdbc.update("UPDATE settlement_balances SET policy_version='BASE_ALLOCATION_10_90_V1',held=b'1' WHERE payment_id=?",payment);
            BigDecimal gross=jdbc.queryForObject("SELECT gross FROM settlement_balances WHERE payment_id=?",BigDecimal.class,payment);
            BigDecimal fractional=gross.multiply(new BigDecimal("0.1")).remainder(BigDecimal.ONE);
            jdbc.update("UPDATE financial_ledger_entries SET signed_amount=signed_amount+? WHERE payment_id=? AND bucket='PLATFORM_FEE'",fractional,payment);
            jdbc.update("UPDATE financial_ledger_entries SET signed_amount=signed_amount-? WHERE payment_id=? AND bucket='EXPERT_PAYABLE'",fractional,payment);
        }
        jdbc.update("UPDATE settlement_balances SET review_sequence=1 WHERE payment_id=?",reviewed.order().payment());
        var script=new org.springframework.core.io.ClassPathResource("db/migration/V46__apply_whole_won_settlement_policy.sql");
        try(var connection=jdbc.getDataSource().getConnection()){
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,script);
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,script);
        }
        long payment=eligible.order().payment();
        var detail=send(eligible.admin(),UserTypeEnum.ADMIN,HttpMethod.GET,"/admin/settlement-queue/"+payment,null,null).data();
        assertThat(detail.path("request").path("state").asText()).isEqualTo("PENDING");
        assertThat(detail.path("request").path("platform_amount").decimalValue()).isEqualByComparingTo("1414141");
        assertThat(detail.path("request").path("expert_amount").decimalValue()).isEqualByComparingTo("12727273");
        assertThat(jdbc.queryForObject("SELECT held FROM settlement_balances WHERE payment_id=?",Boolean.class,reviewed.order().payment())).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM financial_ledger_entries WHERE payment_id=? AND movement_key=?",Integer.class,payment,"whole-won-v2:"+payment)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? AND bucket='PLATFORM_FEE'",BigDecimal.class,payment)).isEqualByComparingTo("1414141");
        assertThat(jdbc.queryForObject("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? AND bucket='EXPERT_PAYABLE'",BigDecimal.class,payment)).isEqualByComparingTo("12727273");
        assertThat(jdbc.queryForObject("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=?",BigDecimal.class,payment)).isEqualByComparingTo("0");
    }

    @Test void wholeWonPartialRefundKeepsLedgerEqualToRoundedBalance() throws Exception {
        var f=simulationFixture(true,"1001");
        var ready=new Ready(f.order(),f.admin(),0,f.account());
        long op=refund(ready,2,"whole-won-boundary-refund");
        assertThat(execute(f.admin(),op).data().path("state").asText()).isEqualTo("SUCCEEDED");
        assertThat(balance(ready).path("platform").decimalValue()).isEqualByComparingTo("99");
        assertThat(balance(ready).path("expert").decimalValue()).isEqualByComparingTo("900");
        assertThat(jdbc.queryForObject("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? AND bucket='PLATFORM_FEE'",BigDecimal.class,f.order().payment())).isEqualByComparingTo("99");
        assertThat(jdbc.queryForObject("SELECT SUM(signed_amount) FROM financial_ledger_entries WHERE payment_id=? AND bucket='EXPERT_PAYABLE'",BigDecimal.class,f.order().payment())).isEqualByComparingTo("900");
        assertThat(jdbc.queryForObject("SELECT held FROM settlement_balances WHERE payment_id=?",Boolean.class,f.order().payment())).isTrue();
    }
}
