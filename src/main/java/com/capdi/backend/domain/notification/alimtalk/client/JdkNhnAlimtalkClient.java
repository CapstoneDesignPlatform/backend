package com.capdi.backend.domain.notification.alimtalk.client;

import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkException;
import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkProperties;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/** Fixed NHN origin, no redirects/retries, bounded response and no request/response logging. */
public final class JdkNhnAlimtalkClient implements NhnAlimtalkClient {
    private static final URI API_ORIGIN = URI.create("https://kakaotalk-bizmessage.api.nhncloudservice.com");
    private static final int MAX_RESPONSE_BYTES = 65_536;
    private final NhnAlimtalkProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient client;
    private final URI origin;

    public JdkNhnAlimtalkClient(NhnAlimtalkProperties properties, ObjectMapper mapper) {
        this(properties, mapper, API_ORIGIN);
    }

    JdkNhnAlimtalkClient(NhnAlimtalkProperties properties, ObjectMapper mapper, URI origin) {
        this.properties = properties;
        this.mapper = mapper;
        this.origin = origin;
        this.client = HttpClient.newBuilder().connectTimeout(properties.getConnectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override public SendResult sendRaw(RawMessageRequest body, String idempotencyKey) {
        properties.requireSendConfiguration();
        if (idempotencyKey == null || !idempotencyKey.matches("[A-Za-z0-9_-]{16,100}")) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
        }
        String path = "/alimtalk/v2.3/appkeys/" + segment(properties.requireAppKey()) + "/raw-messages";
        byte[] json;
        try { json = mapper.writeValueAsBytes(body); }
        catch (Exception e) { throw new NhnAlimtalkException(NhnAlimtalkException.Failure.INVALID_RESPONSE); }
        HttpRequest request = HttpRequest.newBuilder(origin.resolve(path)).timeout(properties.getReadTimeout())
                .header("X-Secret-Key", properties.requireSecretKey())
                .header("X-NC-API-IDEMPOTENCY-KEY", idempotencyKey)
                .header("Content-Type", "application/json;charset=UTF-8")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json)).build();
        JsonNode root = send(request, true);
        JsonNode header = root.path("header");
        if (!header.path("isSuccessful").isBoolean() || !header.path("resultCode").canConvertToInt()) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.INVALID_RESPONSE);
        }
        int resultCode = header.path("resultCode").intValue();
        if (!header.path("isSuccessful").booleanValue()) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.PROVIDER_REJECTED, null, resultCode);
        }
        JsonNode message = root.path("message");
        String requestId = textOrNull(message, "requestId");
        if (requestId == null || !message.path("sendResults").isArray()) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.INVALID_RESPONSE);
        }
        List<RecipientSubmission> recipients = new ArrayList<>();
        for (JsonNode item : message.path("sendResults")) {
            if (!item.path("recipientSeq").canConvertToInt() || !item.path("resultCode").canConvertToInt()) {
                throw new NhnAlimtalkException(NhnAlimtalkException.Failure.INVALID_RESPONSE);
            }
            recipients.add(new RecipientSubmission(item.path("recipientSeq").intValue(), item.path("resultCode").intValue()));
        }
        return new SendResult(requestId, true, resultCode, List.copyOf(recipients));
    }

    @Override public MessageStatus getMessage(String requestId, int recipientSeq) {
        properties.requireQueryConfiguration();
        if (recipientSeq < 0 || requestId == null || !requestId.matches("[A-Za-z0-9_-]{1,200}")) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
        }
        String path = "/alimtalk/v2.3/appkeys/" + segment(properties.requireAppKey()) + "/messages/"
                + segment(requestId) + "/" + recipientSeq;
        HttpRequest request = HttpRequest.newBuilder(origin.resolve(path)).timeout(properties.getReadTimeout())
                .header("X-Secret-Key", properties.requireSecretKey())
                .header("Content-Type", "application/json;charset=UTF-8")
                .header("Accept", "application/json").GET().build();
        JsonNode root = send(request, false);
        JsonNode header = root.path("header"), message = root.path("message");
        if (!header.path("isSuccessful").isBoolean() || !header.path("resultCode").canConvertToInt()) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.INVALID_RESPONSE);
        }
        if (!header.path("isSuccessful").booleanValue()) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.PROVIDER_REJECTED, null,
                    header.path("resultCode").intValue());
        }
        if (!message.path("recipientSeq").canConvertToInt()) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.INVALID_RESPONSE);
        }
        return new MessageStatus(textOrNull(message, "requestId"), message.path("recipientSeq").intValue(),
                textOrNull(message, "messageStatus"), textOrNull(message, "resultCode"),
                textOrNull(message, "resultCodeName"), textOrNull(message, "requestDate"),
                textOrNull(message, "receiveDate"), textOrNull(message, "resendStatus"),
                textOrNull(message, "resendResultCode"));
    }

    private JsonNode send(HttpRequest request, boolean write) {
        HttpResponse<byte[]> response;
        try {
            response = client.send(request, ignored -> new LimitedBody());
        } catch (NhnAlimtalkException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new NhnAlimtalkException(write ? NhnAlimtalkException.Failure.TIMEOUT_UNKNOWN
                    : NhnAlimtalkException.Failure.NETWORK);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NhnAlimtalkException(write ? NhnAlimtalkException.Failure.TIMEOUT_UNKNOWN
                    : NhnAlimtalkException.Failure.NETWORK);
        } catch (IOException | RuntimeException e) {
            throw new NhnAlimtalkException(write ? NhnAlimtalkException.Failure.NETWORK_UNKNOWN
                    : NhnAlimtalkException.Failure.NETWORK);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.PROVIDER_HTTP, response.statusCode(), null);
        }
        try {
            return mapper.readTree(response.body());
        } catch (IOException | RuntimeException ignored) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.INVALID_RESPONSE);
        }
    }

    private static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
    private static String textOrNull(JsonNode n, String key) {
        JsonNode value = n.path(key);
        return value.isTextual() && !value.textValue().isBlank() ? value.textValue() : null;
    }

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final java.util.concurrent.CompletableFuture<byte[]> result = new java.util.concurrent.CompletableFuture<>();
        private Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody() { return result; }
        public void onSubscribe(Flow.Subscription subscription) { this.subscription = subscription; subscription.request(1); }
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > MAX_RESPONSE_BYTES - bytes.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IOException("response limit"));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        public void onError(Throwable throwable) { result.completeExceptionally(new IOException("transport failure")); }
        public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
