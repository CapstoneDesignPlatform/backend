package com.capdi.backend.domain.notification.alimtalk.client;

import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkException;
import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkProperties;
import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkNotificationService;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.RawMessageRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class JdkNhnAlimtalkClientTest {
    private HttpServer server;

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test void sendsRawMessageWithSecretAndIdempotencyHeadersAndMapsSafeResponse() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> secretHeader = new AtomicReference<>();
        AtomicReference<String> idempotencyHeader = new AtomicReference<>();
        startServer(exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            secretHeader.set(exchange.getRequestHeaders().getFirst("X-Secret-Key"));
            idempotencyHeader.set(exchange.getRequestHeaders().getFirst("X-NC-API-IDEMPOTENCY-KEY"));
            respond(exchange, 200, """
                    {"header":{"resultCode":0,"resultMessage":"ok","isSuccessful":true},
                     "message":{"requestId":"req-synthetic-1","sendResults":[{"recipientSeq":0,"recipientNo":"01000000000","resultCode":0,"resultMessage":"accepted"}]}}
                    """);
        });
        NhnAlimtalkProperties properties = configured();
        JdkNhnAlimtalkClient client = client(properties);

        var result = client.sendRaw(new RawMessageRequest("sender-fixture", "template-fixture", "request-key-123456",
                null, List.of(new com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.RawRecipient(
                "01000000000", "합성 내용", "recipient-fixture"))), "request-key-123456");

        assertEquals("req-synthetic-1", result.requestId());
        assertTrue(result.accepted());
        assertEquals(0, result.recipients().getFirst().recipientSeq());
        assertEquals(0, result.recipients().getFirst().resultCode());
        assertEquals("synthetic-secret", secretHeader.get());
        assertEquals("request-key-123456", idempotencyHeader.get());
        assertTrue(body.get().contains("\"senderKey\":\"sender-fixture\""));
        assertFalse(body.get().contains("X-Secret-Key"));
    }

    @Test void queriesSingleRecipientAndReturnsStatusWithoutPhoneOrMessageBody() throws Exception {
        startServer(exchange -> {
            assertEquals("GET", exchange.getRequestMethod());
            assertEquals("/alimtalk/v2.3/appkeys/app-fixture/messages/req-fixture/3", exchange.getRequestURI().getPath());
            respond(exchange, 200, """
                    {"header":{"resultCode":0,"resultMessage":"ok","isSuccessful":true},
                     "message":{"requestId":"req-fixture","recipientSeq":3,"recipientNo":"01000000000",
                     "content":"PRIVATE BODY","messageStatus":"COMPLETED","resultCode":"MRC01",
                     "resultCodeName":"SUCCESS","requestDate":"2026-01-01 00:00","receiveDate":"2026-01-01 00:01"}}
                    """);
        });
        var status = client(configured()).getMessage("req-fixture", 3);
        assertEquals("COMPLETED", status.messageStatus());
        assertEquals("MRC01", status.resultCode());
        assertEquals(9, status.getClass().getRecordComponents().length);
        String serialized = new ObjectMapper().writeValueAsString(status);
        assertFalse(serialized.contains("01000000000"));
        assertFalse(serialized.contains("PRIVATE BODY"));
    }

    @Test void providerErrorIsSeparatedAndRawResponseNeverEntersException() throws Exception {
        startServer(exchange -> respond(exchange, 200,
                "{\"header\":{\"resultCode\":1234,\"resultMessage\":\"recipient-private-detail\",\"isSuccessful\":false}}"));
        NhnAlimtalkException ex = assertThrows(NhnAlimtalkException.class,
                () -> client(configured()).sendRaw(new RawMessageRequest("sender-fixture", "template-fixture", null,
                        null, List.of()), "request-key-123456"));
        assertEquals(NhnAlimtalkException.Failure.PROVIDER_REJECTED, ex.failure());
        assertEquals(1234, ex.providerCode());
        assertFalse(ex.getMessage().contains("recipient-private-detail"));
    }

    @Test void httpErrorIsDifferentFromNhnApiRejectionAndBodyIsNotExposed() throws Exception {
        startServer(exchange -> respond(exchange, 503, "provider-body-must-not-leak"));
        NhnAlimtalkException ex = assertThrows(NhnAlimtalkException.class,
                () -> client(configured()).sendRaw(new RawMessageRequest("sender-fixture", "template-fixture", null,
                        null, List.of()), "request-key-123456"));
        assertEquals(NhnAlimtalkException.Failure.PROVIDER_HTTP, ex.failure());
        assertEquals(503, ex.httpStatus());
        assertFalse(ex.getMessage().contains("provider-body-must-not-leak"));
    }

    @Test void sendTimeoutIsUnknownAndNeverAutomaticallyRetried() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        startServer(exchange -> {
            calls.incrementAndGet();
            try { Thread.sleep(500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            try { respond(exchange, 200, "{\"header\":{\"resultCode\":0,\"isSuccessful\":true},\"message\":{\"requestId\":\"late\",\"sendResults\":[]}}"); }
            catch (Exception ignored) { }
        });
        NhnAlimtalkProperties properties = configured();
        properties.setReadTimeout(Duration.ofMillis(100));
        NhnAlimtalkException ex = assertThrows(NhnAlimtalkException.class,
                () -> client(properties).sendRaw(new RawMessageRequest("sender-fixture", "template-fixture", null,
                        null, List.of()), "request-key-123456"));
        assertEquals(NhnAlimtalkException.Failure.TIMEOUT_UNKNOWN, ex.failure());
        Thread.sleep(100);
        assertEquals(1, calls.get());
    }

    @Test void disabledOrUnapprovedConfigurationBlocksBeforeTransport() {
        AtomicInteger calls = new AtomicInteger();
        var fake = new NhnAlimtalkClient() {
            public com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.SendResult sendRaw(RawMessageRequest r, String k) {
                calls.incrementAndGet(); return null;
            }
            public com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.MessageStatus getMessage(String id, int seq) {
                calls.incrementAndGet(); return null;
            }
        };
        NhnAlimtalkProperties properties = configured();
        properties.setEnabled(false);
        var service = new NhnAlimtalkNotificationService(properties, fake);
        NhnAlimtalkException disabled = assertThrows(NhnAlimtalkException.class,
                () -> service.sendApprovedTemplate("01000000000", "합성 내용", "request-key-123456"));
        assertEquals(NhnAlimtalkException.Failure.DISABLED, disabled.failure());
        properties.setEnabled(true);
        properties.setTemplateApproved(false);
        NhnAlimtalkException unapproved = assertThrows(NhnAlimtalkException.class,
                () -> service.sendApprovedTemplate("01000000000", "합성 내용", "request-key-123456"));
        assertEquals(NhnAlimtalkException.Failure.CONFIGURATION, unapproved.failure());
        assertEquals(0, calls.get());
    }

    private NhnAlimtalkProperties configured() {
        var properties = new NhnAlimtalkProperties();
        properties.setEnabled(true);
        properties.setAppKey("app-fixture");
        properties.setSecretKey("synthetic-secret");
        properties.setSenderKey("sender-fixture");
        properties.setTemplateCode("template-fixture");
        properties.setTemplateApproved(true);
        return properties;
    }

    private JdkNhnAlimtalkClient client(NhnAlimtalkProperties properties) {
        return new JdkNhnAlimtalkClient(properties, new ObjectMapper(),
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
    }

    private void startServer(com.sun.net.httpserver.HttpHandler handler) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) { out.write(bytes); }
    }
}
