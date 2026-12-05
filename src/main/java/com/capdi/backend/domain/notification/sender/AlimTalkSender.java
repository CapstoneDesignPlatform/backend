package com.capdi.backend.domain.notification.sender;

import java.util.Map;

public interface AlimTalkSender {

	void send(String templateCode, String phone, Map<String, String> params);

	/** Authentication-number template path (separate NHN endpoint). */
	void sendAuth(String templateCode, String phone, Map<String, String> params);
}
