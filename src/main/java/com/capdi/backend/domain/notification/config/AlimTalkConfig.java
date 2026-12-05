package com.capdi.backend.domain.notification.config;

import com.capdi.backend.domain.notification.sender.AlimTalkSender;
import com.capdi.backend.domain.notification.sender.LoggingAlimTalkSender;
import com.capdi.backend.domain.notification.sender.NhnAlimTalkSender;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Slf4j
@Configuration
@EnableAsync
@EnableScheduling
@EnableConfigurationProperties(AlimTalkProperties.class)
public class AlimTalkConfig {

	@Bean
	AlimTalkSender alimTalkSender(RestClient.Builder builder, AlimTalkProperties props, Environment env) {
		if (!StringUtils.hasText(props.appKey())) {
			// 운영에서 키가 빠지면 인증번호가 안 나가는데 성공 응답이 되므로 기동을 막는다
			if (env.acceptsProfiles(Profiles.of("prod"))) {
				throw new IllegalStateException("prod 프로필에는 NHN_ALIMTALK_APP_KEY 또는 NHN_ALIMTALK_APPKEY가 필요합니다");
			}
			log.warn("NHN AlimTalk appkey 미설정 – 로그 발송 사용");
			return new LoggingAlimTalkSender();
		}
		builder.requestFactory(ClientHttpRequestFactoryBuilder.detect().build(
				ClientHttpRequestFactorySettings.defaults()
						.withConnectTimeout(Duration.ofSeconds(3))
						.withReadTimeout(Duration.ofSeconds(3))));
		return new NhnAlimTalkSender(builder, props);
	}
}
