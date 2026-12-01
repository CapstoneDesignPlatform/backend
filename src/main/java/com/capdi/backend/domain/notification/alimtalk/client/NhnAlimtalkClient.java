package com.capdi.backend.domain.notification.alimtalk.client;

import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.MessageStatus;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.RawMessageRequest;
import com.capdi.backend.domain.notification.alimtalk.dto.NhnAlimtalkDtos.SendResult;

public interface NhnAlimtalkClient {
    SendResult sendRaw(RawMessageRequest request, String idempotencyKey);
    MessageStatus getMessage(String requestId, int recipientSeq);
}
