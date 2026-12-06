package com.capdi.backend.domain.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("nhn.alimtalk")
public record AlimTalkProperties(String appKey, String secretKey, String senderKey, int dailyLimit,
		boolean expertNewRequestEnabled, Templates templates) {

	public record Templates(String guestCreateAuth, String guestLookupAuth, String annCreated, String bidReceived,
			String annOpenReminder, String paymentCompleted, String expertNewRequest) {
	}
}
