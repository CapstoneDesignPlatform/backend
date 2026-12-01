package com.capdi.backend.domain.notification.alimtalk.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class NhnAlimtalkDtos {
    private NhnAlimtalkDtos() { }

    /** Admin test endpoint body. Template code and sender key are server-side configuration. */
    public record AdminTestSendRequest(
            @NotBlank @Pattern(regexp = "[0-9]{8,15}") String recipientNo,
            @NotBlank @Size(max = 1300) String content) { }

    /** Minimal NHN raw-messages contract used by CAPDI. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RawMessageRequest(String senderKey, String templateCode, String senderGroupingKey,
                                    String createUser, List<RawRecipient> recipientList) { }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RawRecipient(String recipientNo, String content, String recipientGroupingKey) { }

    public record SendResult(String requestId, boolean accepted, Integer providerResultCode,
                             List<RecipientSubmission> recipients) { }
    public record RecipientSubmission(Integer recipientSeq, Integer resultCode) { }

    public record MessageStatus(String requestId, Integer recipientSeq, String messageStatus,
                                String resultCode, String resultCodeName, String requestDate,
                                String receiveDate, String resendStatus, String resendResultCode) { }
}
