package com.capdi.backend.domain.notification.alimtalk;

import com.capdi.backend.domain.notification.alimtalk.client.NhnAlimtalkClient;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.MessageStatus;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.RawMessageRequest;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.RawRecipient;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.SendResult;

import java.util.List;

/** Domain-facing notification service. Expert verification workflows can call this without knowing NHN HTTP details. */
public class NhnAlimtalkNotificationService {
    private final NhnAlimtalkProperties properties;
    private final NhnAlimtalkClient client;

    public NhnAlimtalkNotificationService(NhnAlimtalkProperties properties, NhnAlimtalkClient client) {
        this.properties = properties;
        this.client = client;
    }

    public SendResult sendApprovedTemplate(String recipientNo, String content, String idempotencyKey) {
        properties.requireSendConfiguration();
        if (recipientNo == null || !recipientNo.matches("[0-9]{8,15}") || content == null
                || content.isBlank() || content.length() > 1300 || idempotencyKey == null
                || !idempotencyKey.matches("[A-Za-z0-9_-]{16,100}")) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
        }
        var body = new RawMessageRequest(properties.getSenderKey(), properties.getTemplateCode(), null,
                null, List.of(new RawRecipient(recipientNo, content, null)));
        return client.sendRaw(body, idempotencyKey);
    }

    public MessageStatus getMessageStatus(String requestId, int recipientSeq) {
        properties.requireQueryConfiguration();
        return client.getMessage(requestId, recipientSeq);
    }
}
