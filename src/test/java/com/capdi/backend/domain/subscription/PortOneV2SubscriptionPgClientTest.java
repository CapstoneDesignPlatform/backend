package com.capdi.backend.domain.subscription;

import com.capdi.backend.domain.payment.gateway.portone.PortOneTransport;
import com.capdi.backend.domain.subscription.gateway.PortOneV2SubscriptionPgClient;
import com.capdi.backend.domain.subscription.gateway.SubscriptionPgClient.Outcome;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PortOneV2SubscriptionPgClientTest {
    private static final String STORE="store-synthetic";
    private static final String CHANNEL="channel-synthetic";
    private static final String CUSTOMER="sub_synthetic-customer";
    private static final String ISSUE="00000000-0000-0000-0000-000000000034";
    private static final String KEY="billing-key-synthetic-do-not-use";
    private static final String ORDER="subr_17_2";
    private static final String SECRET="synthetic-secret-never-real";
    private final ObjectMapper mapper=new ObjectMapper();
    private final FakeTransport transport=new FakeTransport();
    private PortOneV2SubscriptionPgClient client;

    @BeforeEach void setUp() {
        client=new PortOneV2SubscriptionPgClient(true,STORE,CHANNEL,null,SECRET,Duration.ofSeconds(60),transport,mapper);
        transport.billingKeyReply=reply(200,keyJson(ISSUE,CUSTOMER,STORE,KEY));
    }

    @Test void registrationChecksIssuedKeyCustomerStoreIssueAndSandboxChannel() {
        transport.billingKeyReply=reply(200,keyJson(ISSUE,CUSTOMER,STORE,KEY));
        var result=client.register(KEY,CUSTOMER,ISSUE);
        assertThat(result.outcome()).isEqualTo(Outcome.SUCCEEDED);
        assertThat(result.customerRef()).isEqualTo(CUSTOMER);
        assertThat(result.billingKey()).isEqualTo(KEY);
        assertThat(transport.billingKeyLookups).containsExactly(KEY);
        assertThat(result.toString()).doesNotContain(KEY,SECRET);
        assertThat(client.toString()).doesNotContain(KEY,SECRET);
    }

    @Test void registrationMismatchAndMissingProviderResultRemainUnknown() {
        transport.billingKeyReply=reply(200,keyJson(ISSUE,"other-customer",STORE,KEY));
        assertThat(client.register(KEY,CUSTOMER,ISSUE).outcome()).isEqualTo(Outcome.UNKNOWN);
        transport.billingKeyReply=reply(404,"{}");
        assertThat(client.register(KEY,CUSTOMER,ISSUE).outcome()).isEqualTo(Outcome.UNKNOWN);
    }

    @Test void registrationRecoveryFindsTheUniqueIssueByCustomerThenVerifiesDetail() {
        transport.billingKeysReply=reply(200,"{\"items\":[{\"billingKey\":\""+KEY+"\",\"issuedAt\":\"2026-11-30T00:00:00Z\"}],\"page\":{\"number\":0,\"size\":100,\"totalCount\":1}}");
        transport.billingKeyReply=reply(200,keyJson(ISSUE,CUSTOMER,STORE,KEY));
        var result=client.findRegistration(CUSTOMER,ISSUE);
        assertThat(result.outcome()).isEqualTo(Outcome.SUCCEEDED);
        assertThat(transport.billingKeyListLookups).isEqualTo(1);
        assertThat(transport.billingKeyLookups).containsExactly(KEY);
    }

    @Test void ambiguousRegistrationListingFailsClosed() {
        transport.billingKeysReply=reply(200,"{\"items\":[{\"billingKey\":\""+KEY+"\",\"issuedAt\":\"2026-11-30T00:00:00Z\"}],\"page\":{\"number\":0,\"size\":100,\"totalCount\":2}}");
        assertThat(client.findRegistration(CUSTOMER,ISSUE).outcome()).isEqualTo(Outcome.UNKNOWN);
        assertThat(transport.billingKeyLookups).isEmpty();
    }

    @Test void chargePostsOnceWithStableIdentityThenRequiresVerifiedPaidLookup() throws Exception {
        transport.paymentReply=reply(200,paidPayment(ORDER,CUSTOMER,"2026-11-30T01:02:03Z"));
        transport.paymentReplies.add(reply(404,"{}"));
        var result=client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW");
        assertThat(result.outcome()).isEqualTo(Outcome.SUCCEEDED);
        assertThat(result.paymentId()).isEqualTo("txn-synthetic-1");
        assertThat(result.amount()).isEqualByComparingTo("12000");
        assertThat(transport.postCalls).isEqualTo(1);
        assertThat(transport.lookupCalls).isEqualTo(2); // one preflight lookup and one post-charge verification
        var body=mapper.readTree(transport.lastPostBody);
        assertThat(body.path("storeId").asText()).isEqualTo(STORE);
        assertThat(body.path("channelKey").asText()).isEqualTo(CHANNEL);
        assertThat(body.path("billingKey").asText()).isEqualTo(KEY);
        assertThat(body.path("customer").path("id").asText()).isEqualTo(CUSTOMER);
        assertThat(body.path("amount").path("total").asLong()).isEqualTo(12000);
        assertThat(transport.idempotencyKeys).hasSize(1).first().matches(value -> value.matches("[A-Za-z0-9_-]{16,256}"));
    }

    @Test void providerFailureIsClassifiedOnlyFromVerifiedGetSnapshot() {
        transport.paymentReply=reply(200,failedPayment(ORDER,CUSTOMER));
        transport.paymentReplies.add(reply(404,"{}"));
        assertThat(client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW").outcome()).isEqualTo(Outcome.FAILED);
        transport.paymentReply=reply(404,"{}");
        assertThat(client.findCharge(CUSTOMER,ORDER).outcome()).isEqualTo(Outcome.UNKNOWN);
    }

    @Test void chargeTimeoutPerformsLookupButNeverResendsPost() {
        transport.throwOnPost=true;
        transport.paymentReply=reply(200,paidPayment(ORDER,CUSTOMER,"2026-11-30T01:02:03Z"));
        transport.paymentReplies.add(reply(404,"{}"));
        var result=client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW");
        assertThat(result.outcome()).isEqualTo(Outcome.SUCCEEDED);
        assertThat(transport.postCalls).isEqualTo(1);
        assertThat(transport.lookupCalls).isEqualTo(2); // timeout still resolves only through GET
    }

    @Test void paymentIdentityAmountCurrencyAndChannelMustMatchBeforePaid() {
        transport.paymentReply=reply(200,paidPayment("different-order",CUSTOMER,"2026-11-30T01:02:03Z"));
        transport.paymentReplies.add(reply(404,"{}"));
        assertThat(client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW").outcome()).isEqualTo(Outcome.UNKNOWN);
        transport.paymentReply=reply(200,paidPayment(ORDER,"other-customer","2026-11-30T01:02:03Z"));
        transport.paymentReplies.add(reply(404,"{}"));
        assertThat(client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW").outcome()).isEqualTo(Outcome.UNKNOWN);
        transport.paymentReply=reply(200,paidPayment(ORDER,CUSTOMER,"not-a-date"));
        transport.paymentReplies.add(reply(404,"{}"));
        assertThat(client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW").outcome()).isEqualTo(Outcome.UNKNOWN);
    }

    @Test void duplicateInvocationUsesSameProviderIdempotencyIdentity() {
        transport.paymentReply=reply(200,paidPayment(ORDER,CUSTOMER,"2026-11-30T01:02:03Z"));
        transport.paymentReplies.add(reply(404,"{}"));
        client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW");
        client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW");
        assertThat(transport.postCalls).isEqualTo(1);
        assertThat(transport.idempotencyKeys).hasSize(1);
        assertThat(transport.lookupCalls).isEqualTo(3);
    }

    @Test void wrongChannelBillingKeyBlocksPostAndMissingSecretCannotEnableClient() {
        transport.billingKeyReply=reply(200,keyJson(ISSUE,CUSTOMER,STORE,KEY).replace(CHANNEL,"wrong-channel"));
        assertThat(client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW").outcome()).isEqualTo(Outcome.UNKNOWN);
        transport.billingKeyReply=reply(404,"{}");
        assertThat(client.charge(KEY,CUSTOMER,ORDER,new BigDecimal("12000"),"KRW").outcome()).isEqualTo(Outcome.UNKNOWN);
        assertThat(transport.postCalls).isZero();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new PortOneV2SubscriptionPgClient(true,STORE,CHANNEL,
                null,"",Duration.ofSeconds(60),transport,mapper)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new PortOneV2SubscriptionPgClient(false,null,null,null,null,null,null,null).available()).isFalse();
    }

    private static String keyJson(String issueId,String customer,String store,String key) {
        return "{\"status\":\"ISSUED\",\"billingKey\":\""+key+"\",\"storeId\":\""+store
                +"\",\"merchantId\":\"merchant-synthetic\",\"issueId\":\""+issueId
                +"\",\"customer\":{\"id\":\""+customer+"\"},\"channels\":[{\"type\":\"TEST\",\"key\":\""+CHANNEL+"\"}]}";
    }
    private static String paidPayment(String id,String customer,String paidAt) {
        return "{\"status\":\"PAID\",\"id\":\""+id+"\",\"transactionId\":\"txn-synthetic-1\","
                +"\"storeId\":\""+STORE+"\",\"version\":\"V2\",\"merchantId\":\"merchant-synthetic\","
                +"\"customer\":{\"id\":\""+customer+"\"},\"amount\":{\"total\":12000},\"currency\":\"KRW\","
                +"\"channel\":{\"type\":\"TEST\",\"key\":\""+CHANNEL+"\"},\"paidAt\":\""+paidAt+"\"}";
    }
    private static String failedPayment(String id,String customer) {
        return "{\"status\":\"FAILED\",\"id\":\""+id+"\",\"storeId\":\""+STORE
                +"\",\"version\":\"V2\",\"customer\":{\"id\":\""+customer
                +"\"},\"amount\":{\"total\":12000},\"currency\":\"KRW\"}";
    }
    private static PortOneTransport.Reply reply(int status,String json) {
        return new PortOneTransport.Reply(status,json.getBytes(StandardCharsets.UTF_8));
    }

    static final class FakeTransport implements PortOneTransport {
        Reply billingKeyReply=reply(200,"{}");
        Reply billingKeysReply=reply(200,"{\"items\":[],\"page\":{\"number\":0,\"size\":100,\"totalCount\":0}}");
        Reply paymentReply=reply(404,"{}");
        final List<String> billingKeyLookups=new ArrayList<>(), idempotencyKeys=new ArrayList<>();
        final java.util.ArrayDeque<Reply> paymentReplies=new java.util.ArrayDeque<>();
        int billingKeyListLookups,postCalls,lookupCalls;
        boolean throwOnPost;
        String lastPostBody;
        public Reply get(String paymentId,String storeId,String secret,Duration timeout) {
            lookupCalls++; assertThat(paymentId).isEqualTo(ORDER); assertThat(storeId).isEqualTo(STORE); assertThat(secret).isEqualTo(SECRET);
            return paymentReplies.isEmpty()?paymentReply:paymentReplies.removeFirst();
        }
        public Reply getBillingKey(String billingKey,String storeId,String secret,Duration timeout) {
            billingKeyLookups.add(billingKey); assertThat(storeId).isEqualTo(STORE); assertThat(secret).isEqualTo(SECRET);
            return billingKeyReply;
        }
        public Reply getBillingKeys(String storeId,String customerId,String secret,Duration timeout) {
            billingKeyListLookups++; assertThat(storeId).isEqualTo(STORE); assertThat(customerId).isEqualTo(CUSTOMER);
            assertThat(secret).isEqualTo(SECRET); return billingKeysReply;
        }
        public Reply postBillingKeyPayment(String paymentId,String secret,String idempotencyKey,String json,Duration timeout) {
            postCalls++; assertThat(paymentId).isEqualTo(ORDER); assertThat(secret).isEqualTo(SECRET);
            idempotencyKeys.add(idempotencyKey); lastPostBody=json;
            if (throwOnPost) throw new IllegalStateException("synthetic timeout");
            return reply(200,"{}");
        }
    }
}
