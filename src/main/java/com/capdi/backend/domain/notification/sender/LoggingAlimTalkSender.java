package com.capdi.backend.domain.notification.sender;

import com.capdi.backend.global.util.PhoneNumbers;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class LoggingAlimTalkSender implements AlimTalkSender {

	@Override
	public void send(String templateCode, String phone, Map<String, String> params) {
		log.info("[AlimTalk-LOG] template={} to={} params={}", templateCode, PhoneNumbers.mask(phone), params);
	}

	@Override
	public void sendAuth(String templateCode, String phone, Map<String, String> params) {
		send(templateCode, phone, params);
	}
}
