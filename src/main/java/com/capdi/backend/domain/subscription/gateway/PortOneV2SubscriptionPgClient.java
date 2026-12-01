package com.capdi.backend.domain.subscription.gateway;

import com.capdi.backend.domain.payment.gateway.portone.PortOneSettings;
import com.capdi.backend.domain.payment.gateway.portone.PortOneTransport;
import com.capdi.backend.domain.subscription.gateway.SubscriptionPgClient.Charge;
import com.capdi.backend.domain.subscription.gateway.SubscriptionPgClient.Outcome;
import com.capdi.backend.domain.subscription.gateway.SubscriptionPgClient.Registration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/** PortOne V2 Billing Key adapter. It never logs request/response data or retries a charge POST. */
public final class PortOneV2SubscriptionPgClient implements SubscriptionPgClient {
    private static final String PROVIDER = "PORTONE_V2";
    private static final String ORDER_NAME = "CAPDI expert subscription";
    private final boolean enabled;
    private final String storeId, channelKey, merchantId, apiSecret;
    private final Duration timeout;
    private final PortOneTransport transport;
    private final ObjectMapper mapper;

    public PortOneV2SubscriptionPgClient(boolean enabled, String storeId, String channelKey, String merchantId,
                                        String apiSecret, Duration timeout, PortOneTransport transport,
                                        ObjectMapper mapper) {
        this.enabled=enabled;
        this.storeId=storeId;
        this.channelKey=channelKey;
        this.merchantId=merchantId==null || merchantId.isBlank()?null:merchantId;
        this.apiSecret=apiSecret;
        this.timeout=timeout;
        this.transport=transport;
        this.mapper=mapper;
        if (enabled && (!PortOneSettings.identifier(storeId) || !PortOneSettings.identifier(channelKey)
                || this.merchantId!=null && !PortOneSettings.identifier(this.merchantId)
                || apiSecret==null || apiSecret.isBlank() || apiSecret.length()>4096
                || timeout==null || timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofSeconds(120))>0
                || transport==null || mapper==null))
            throw new IllegalArgumentException("PortOne subscription configuration invalid");
    }

    @Override public String provider() { return PROVIDER; }
    @Override public boolean available() { return enabled; }

    /** registrationToken is the opaque billingKey returned by requestIssueBillingKey; it is never logged. */
    @Override public Registration register(String registrationToken, String expectedCustomerRef, String registrationId) {
        if (!enabled || !validReference(expectedCustomerRef) || !validIssueId(registrationId) || !validBillingKey(registrationToken))
            return unknownRegistration(expectedCustomerRef);
        return readRegistration(registrationToken, expectedCustomerRef, registrationId);
    }

    /** Recovery uses the customer-scoped listing, then the detail API; ambiguity remains UNKNOWN. */
    @Override public Registration findRegistration(String expectedCustomerRef, String registrationId) {
        if (!enabled || !validReference(expectedCustomerRef) || !validIssueId(registrationId))
            return unknownRegistration(expectedCustomerRef);
        try {
            var list=transport.getBillingKeys(storeId,expectedCustomerRef,apiSecret,timeout);
            if (list==null || list.status()!=200 || list.body()==null || list.body().length>65536)
                return unknownRegistration(expectedCustomerRef);
            JsonNode root=mapper.readTree(list.body());
            JsonNode items=root.path("items");
            long total=root.path("page").path("totalCount").asLong(-1);
            if (!items.isArray() || total<0 || total>100 || items.size()>100 || total!=items.size())
                return unknownRegistration(expectedCustomerRef);
            Registration match=null;
            for (JsonNode item:items) {
                String key=text(item,"billingKey");
                if (!validBillingKey(key)) return unknownRegistration(expectedCustomerRef);
                Registration current=readRegistration(key,expectedCustomerRef,registrationId);
                if (current.outcome()==Outcome.SUCCEEDED) {
                    if (match!=null) return unknownRegistration(expectedCustomerRef);
                    match=current;
                }
            }
            return match==null?unknownRegistration(expectedCustomerRef):match;
        } catch (RuntimeException | java.io.IOException ignored) {
            return unknownRegistration(expectedCustomerRef);
        }
    }

    private Registration readRegistration(String billingKey,String customerRef,String issueId) {
        try {
            var reply=transport.getBillingKey(billingKey,storeId,apiSecret,timeout);
            if (reply==null || reply.status()!=200 || reply.body()==null || reply.body().length>65536)
                return unknownRegistration(customerRef);
            JsonNode key=mapper.readTree(reply.body());
            if (!"ISSUED".equals(text(key,"status")) || !billingKey.equals(text(key,"billingKey"))
                    || !storeId.equals(text(key,"storeId")) || !Objects.equals(issueId,text(key,"issueId"))
                    || !customerRef.equals(text(key.path("customer"),"id"))
                    || merchantId!=null && !merchantId.equals(text(key,"merchantId"))
                    || !hasExpectedTestChannel(key.path("channels")))
                return unknownRegistration(customerRef);
            return new Registration(Outcome.SUCCEEDED,customerRef,billingKey);
        } catch (RuntimeException | java.io.IOException ignored) {
            return unknownRegistration(customerRef);
        }
    }

    @Override public Charge charge(String billingKey,String customerRef,String orderId,BigDecimal amount,String currency) {
        if (!enabled || !validBillingKey(billingKey) || !validReference(customerRef) || !validOrder(orderId)
                || amount==null || amount.signum()<=0 || amount.stripTrailingZeros().scale()>0 || !"KRW".equals(currency))
            return unknownCharge(customerRef,orderId,amount,currency);
        // Fail closed if the stored billing key has been deleted or does not belong to this TEST channel/customer.
        if (!billingKeyUsable(billingKey,customerRef)) return unknownCharge(customerRef,orderId,amount,currency);
        // A payment ID is single-use. Never POST again if PortOne already knows this order, even if it is FAILED.
        // This also makes a configured local retry unable to create a second provider transaction for the cycle.
        try {
            var existing=transport.get(orderId,storeId,apiSecret,timeout);
            if (existing==null) return unknownCharge(customerRef,orderId,amount,currency);
            if (existing.status()==200) return mapPayment(existing,customerRef,orderId,amount,currency);
            if (existing.status()!=404) return unknownCharge(customerRef,orderId,amount,currency);
        } catch (RuntimeException ignored) {
            return unknownCharge(customerRef,orderId,amount,currency);
        }
        // The same stable CAPDI order ID yields the same PortOne payment ID and idempotency identity.
        // The POST is attempted once; every result (including timeout) is resolved only through GET.
        try {
            var payload=mapper.createObjectNode();
            payload.put("storeId",storeId);
            payload.put("billingKey",billingKey);
            payload.put("channelKey",channelKey);
            payload.put("orderName",ORDER_NAME);
            payload.putObject("customer").put("id",customerRef);
            payload.putObject("amount").put("total",amount.longValueExact());
            payload.put("currency",currency);
            transport.postBillingKeyPayment(orderId,apiSecret,idempotencyKey(orderId),mapper.writeValueAsString(payload),timeout);
        } catch (RuntimeException | java.io.IOException ignored) {
            // It may have reached PortOne. Never retry the POST here; perform lookup below.
        }
        return findCharge(customerRef,orderId,amount,currency);
    }

    @Override public Charge findCharge(String customerRef,String orderId) {
        return findCharge(customerRef,orderId,null,null);
    }

    private Charge findCharge(String customerRef,String orderId,BigDecimal expectedAmount,String expectedCurrency) {
        if (!enabled || !validReference(customerRef) || !validOrder(orderId))
            return unknownCharge(customerRef,orderId,expectedAmount,expectedCurrency);
        try {
            var reply=transport.get(orderId,storeId,apiSecret,timeout);
            return mapPayment(reply,customerRef,orderId,expectedAmount,expectedCurrency);
        } catch (RuntimeException ignored) {
            return unknownCharge(customerRef,orderId,expectedAmount,expectedCurrency);
        }
    }

    private Charge mapPayment(PortOneTransport.Reply reply,String customerRef,String orderId,
                             BigDecimal expectedAmount,String expectedCurrency) {
        if (reply==null || reply.status()!=200 || reply.body()==null || reply.body().length>65536)
            return unknownCharge(customerRef,orderId,expectedAmount,expectedCurrency);
        try {
            JsonNode payment=mapper.readTree(reply.body());
            BigDecimal actualAmount=payment.path("amount").path("total").isIntegralNumber()
                    ? payment.path("amount").path("total").decimalValue():null;
            String actualCurrency=text(payment,"currency");
            if (!orderId.equals(text(payment,"id")) || !storeId.equals(text(payment,"storeId"))
                    || !"V2".equals(text(payment,"version"))
                    || merchantId!=null && !merchantId.equals(text(payment,"merchantId"))
                    || !customerRef.equals(text(payment.path("customer"),"id"))
                    || actualAmount==null || expectedAmount!=null && actualAmount.compareTo(expectedAmount)!=0
                    || expectedCurrency!=null && !expectedCurrency.equals(actualCurrency))
                return unknownCharge(customerRef,orderId,expectedAmount,expectedCurrency);
            String status=text(payment,"status");
            if ("FAILED".equals(status))
                return new Charge(Outcome.FAILED,customerRef,orderId,null,actualAmount,actualCurrency,null);
            if (!"PAID".equals(status) || !hasExpectedTestChannel(payment.path("channel")))
                return unknownCharge(customerRef,orderId,expectedAmount,expectedCurrency);
            String transactionId=text(payment,"transactionId");
            Instant paidAt=instant(payment,"paidAt");
            if (!validProviderId(transactionId) || paidAt==null)
                return unknownCharge(customerRef,orderId,expectedAmount,expectedCurrency);
            return new Charge(Outcome.SUCCEEDED,customerRef,orderId,transactionId,actualAmount,actualCurrency,paidAt);
        } catch (java.io.IOException ignored) {
            return unknownCharge(customerRef,orderId,expectedAmount,expectedCurrency);
        }
    }

    private boolean billingKeyUsable(String billingKey,String customerRef) {
        try {
            var reply=transport.getBillingKey(billingKey,storeId,apiSecret,timeout);
            if (reply==null || reply.status()!=200 || reply.body()==null || reply.body().length>65536) return false;
            JsonNode key=mapper.readTree(reply.body());
            return "ISSUED".equals(text(key,"status")) && billingKey.equals(text(key,"billingKey"))
                    && storeId.equals(text(key,"storeId")) && customerRef.equals(text(key.path("customer"),"id"))
                    && (merchantId==null || merchantId.equals(text(key,"merchantId")))
                    && hasExpectedTestChannel(key.path("channels"));
        } catch (RuntimeException | java.io.IOException ignored) {
            return false;
        }
    }

    private boolean hasExpectedTestChannel(JsonNode channelOrChannels) {
        if (channelOrChannels.isArray()) {
            for (JsonNode channel:channelOrChannels) if (hasExpectedTestChannel(channel)) return true;
            return false;
        }
        return "TEST".equals(text(channelOrChannels,"type")) && channelKey.equals(text(channelOrChannels,"key"));
    }

    private static Instant instant(JsonNode node,String field) {
        String value=text(node,field);
        try { return Instant.parse(value); } catch (RuntimeException ignored) { return null; }
    }
    private static String text(JsonNode node,String field) {
        JsonNode value=node.path(field);
        return value.isTextual()?value.textValue():null;
    }
    private static boolean validReference(String value) { return PortOneSettings.identifier(value); }
    private static boolean validIssueId(String value) { return value!=null && value.matches("[A-Za-z0-9._:-]{1,128}"); }
    private static boolean validOrder(String value) { return PortOneSettings.identifier(value); }
    private static boolean validBillingKey(String value) {
        return value!=null && !value.isBlank() && value.length()<=512
                && value.chars().allMatch(c->c>32 && c<127 && c!='?' && c!='#');
    }
    private static boolean validProviderId(String value) {
        return value!=null && !value.isBlank() && value.length()<=200
                && value.chars().allMatch(c->c>32 && c<127);
    }
    private static Registration unknownRegistration(String customerRef) {
        return new Registration(Outcome.UNKNOWN,customerRef,null);
    }
    private static Charge unknownCharge(String customerRef,String orderId,BigDecimal amount,String currency) {
        return new Charge(Outcome.UNKNOWN,customerRef,orderId,null,amount,currency,null);
    }
    private static String idempotencyKey(String orderId) {
        try {
            byte[] bytes=java.security.MessageDigest.getInstance("SHA-256").digest(orderId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "capdi-sub-"+HexFormat.of().formatHex(bytes);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable"); }
    }

    @Override public String toString() { return "PortOneV2SubscriptionPgClient[REDACTED]"; }
}
