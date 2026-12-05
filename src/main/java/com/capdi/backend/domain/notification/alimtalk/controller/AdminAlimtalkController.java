package com.capdi.backend.domain.notification.alimtalk.controller;

import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkException;
import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkNotificationService;
import com.capdi.backend.domain.notification.alimtalk.dto.AdminAlimtalkSendResponse;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.AdminTestSendRequest;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.MessageStatus;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.SendResult;
import com.capdi.backend.global.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** All routes are under /admin/** and inherit SecurityConfig's ADMIN role requirement. */
@RestController
@RequestMapping("/admin/notifications/alimtalk")
public class AdminAlimtalkController {
    private final NhnAlimtalkNotificationService service;

    public AdminAlimtalkController(NhnAlimtalkNotificationService service) { this.service = service; }

    @PostMapping("/test-messages")
    public ResponseEntity<ApiResponse<AdminAlimtalkSendResponse>> sendTestMessage(
            @RequestHeader("X-NC-API-IDEMPOTENCY-KEY") String idempotencyKey,
            @Valid @RequestBody AdminTestSendRequest request) {
        SendResult result = service.sendApprovedTemplate(request.recipientNo(), request.content(), idempotencyKey);
        return ResponseEntity.ok(ApiResponse.ok(new AdminAlimtalkSendResponse(result.requestId(), result.accepted(),
                result.providerResultCode(), result.recipients())));
    }

    @GetMapping("/messages/{requestId}/{recipientSeq}")
    public ResponseEntity<ApiResponse<MessageStatus>> getMessageStatus(@PathVariable String requestId,
                                                                        @PathVariable int recipientSeq) {
        return ResponseEntity.ok(ApiResponse.ok(service.getMessageStatus(requestId, recipientSeq)));
    }

    @ExceptionHandler(NhnAlimtalkException.class)
    public ResponseEntity<ApiResponse<Void>> handleNhnFailure(NhnAlimtalkException exception) {
        HttpStatus status = switch (exception.failure()) {
            case DISABLED, CONFIGURATION -> HttpStatus.SERVICE_UNAVAILABLE;
            case TIMEOUT_UNKNOWN, NETWORK_UNKNOWN -> HttpStatus.GATEWAY_TIMEOUT;
            case NETWORK, PROVIDER_HTTP, PROVIDER_REJECTED, INVALID_RESPONSE -> HttpStatus.BAD_GATEWAY;
        };
        String message = switch (exception.failure()) {
            case TIMEOUT_UNKNOWN, NETWORK_UNKNOWN ->
                    "Send result is unknown. Do not retry automatically; check the provider message status.";
            case DISABLED -> "AlimTalk sending is disabled.";
            case CONFIGURATION -> "AlimTalk configuration or template approval is incomplete.";
            default -> "AlimTalk provider request failed. Check status through the provider query API.";
        };
        return ResponseEntity.status(status).body(ApiResponse.fail(message));
    }
}
