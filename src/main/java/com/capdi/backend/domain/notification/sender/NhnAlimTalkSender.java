package com.capdi.backend.domain.notification.sender;

import com.capdi.backend.domain.notification.config.AlimTalkProperties;
import com.capdi.backend.global.util.PhoneNumbers;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
public class NhnAlimTalkSender implements AlimTalkSender {

	private static final String BASE_URL = "https://kakaotalk-bizmessage.api.nhncloudservice.com";

	private final RestClient restClient;
	private final AlimTalkProperties props;

	// requestFactory (timeouts) is set by the caller on the builder so MockRestServiceServer can bind it in tests.
	public NhnAlimTalkSender(RestClient.Builder builder, AlimTalkProperties props) {
		this.restClient = builder.baseUrl(BASE_URL).build();
		this.props = props;
	}

	@Override
	public void send(String templateCode, String phone, Map<String, String> params) {
		post("/alimtalk/v2.3/appkeys/{appkey}/messages", templateCode, phone, params);
	}

	@Override
	public void sendAuth(String templateCode, String phone, Map<String, String> params) {
		post("/alimtalk/v2.3/appkeys/{appkey}/auth/messages", templateCode, phone, params);
	}

	private void post(String path, String templateCode, String phone, Map<String, String> params) {
		SendRequest body = new SendRequest(props.senderKey(), templateCode, List.of(new Recipient(phone, params)));
		SendResponse res;
		try {
			res = restClient.post().uri(path, props.appkey())
					.header("X-Secret-Key", props.secretKey())
					.contentType(MediaType.APPLICATION_JSON)
					.body(body)
					.retrieve()
					.body(SendResponse.class);
		} catch (RestClientException e) {
			log.warn("AlimTalk 요청 실패 to={} type={} status={}", PhoneNumbers.mask(phone), e.getClass().getSimpleName(),
					e instanceof RestClientResponseException re ? re.getStatusCode().value() : null);
			throw new IllegalStateException("AlimTalk 요청 실패", e);
		}
		if (res == null || res.header() == null) {
			fail(phone, null, "empty response");
		}
		if (!res.header().isSuccessful()) {
			fail(phone, res.header().resultCode(), res.header().resultMessage());
		}
		if (res.message() == null || res.message().sendResults() == null || res.message().sendResults().isEmpty()) {
			fail(phone, null, "no sendResults");
		}
		for (Result r : res.message().sendResults()) {
			if (r.resultCode() != 0) {
				fail(phone, r.resultCode(), r.resultMessage());
			}
		}
	}

	private static void fail(String phone, Integer code, String message) {
		log.warn("AlimTalk 발송 실패 resultCode={} resultMessage={} to={}", code, message, PhoneNumbers.mask(phone));
		throw new IllegalStateException("AlimTalk 발송 실패: " + code + " " + message);
	}

	private record SendRequest(String senderKey, String templateCode, List<Recipient> recipientList) {
	}

	private record Recipient(String recipientNo, Map<String, String> templateParameter) {
	}

	private record SendResponse(Header header, Message message) {
	}

	private record Header(Integer resultCode, String resultMessage, boolean isSuccessful) {
	}

	private record Message(List<Result> sendResults) {
	}

	private record Result(int resultCode, String resultMessage) {
	}
}
