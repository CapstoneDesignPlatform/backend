package com.capdi.backend.domain.notification.config;

import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkConfiguration;
import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkNotificationService;
import com.capdi.backend.domain.notification.alimtalk.NhnAlimtalkProperties;
import com.capdi.backend.domain.notification.sender.AlimTalkSender;
import com.capdi.backend.domain.notification.sender.LoggingAlimTalkSender;
import com.capdi.backend.domain.notification.sender.NhnAlimTalkSender;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

class AlimTalkConfigurationIntegrationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> {
                var sources = context.getEnvironment().getPropertySources();
                sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                new ConfigDataApplicationContextInitializer().initialize(context);
            })
            .withPropertyValues("spring.config.location=classpath:/application.yml")
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(RestClient.Builder.class, RestClient::builder)
            .withUserConfiguration(AlimTalkConfig.class, NhnAlimtalkConfiguration.class);

    @ParameterizedTest
    @ValueSource(strings = {"NHN_ALIMTALK_APP_KEY", "NHN_ALIMTALK_APPKEY"})
    void bothNotificationModulesBindEitherAppKeyEnvironmentName(String variable) {
        runner.withPropertyValues(variable + "=synthetic-app-key",
                "NHN_ALIMTALK_SECRET_KEY=synthetic-secret", "NHN_ALIMTALK_SENDER_KEY=synthetic-sender",
                "NHN_ALIMTALK_ENABLED=true", "NHN_ALIMTALK_TEMPLATE_CODE=ADMIN_TEMPLATE",
                "NHN_ALIMTALK_TEMPLATE_APPROVED=true", "NHN_ALIMTALK_DAILY_LIMIT=123")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(NhnAlimtalkNotificationService.class);
                    assertThat(context.getBean(AlimTalkSender.class)).isInstanceOf(NhnAlimTalkSender.class);
                    var admin = context.getBean(NhnAlimtalkProperties.class);
                    var progress = context.getBean(AlimTalkProperties.class);
                    admin.requireSendConfiguration();
                    assertThat(admin.getAppKey()).isEqualTo("synthetic-app-key");
                    assertThat(progress.appKey()).isEqualTo(admin.getAppKey());
                    assertThat(progress.secretKey()).isEqualTo(admin.getSecretKey());
                    assertThat(progress.senderKey()).isEqualTo(admin.getSenderKey());
                    assertThat(progress.dailyLimit()).isEqualTo(123);
                    assertThat(progress.templates().guestCreateAuth()).isEqualTo("GUEST_CREATE_AUTH");
                    assertThat(progress.templates().guestLookupAuth()).isEqualTo("GUEST_LOOKUP_AUTH");
                    assertThat(progress.templates().paymentCompleted()).isEqualTo("PAYMENT_COMPLETED");
                });
    }

    @Test
    void canonicalAppKeyTakesPrecedenceWhenBothNamesAreSet() {
        runner.withPropertyValues("NHN_ALIMTALK_APP_KEY=canonical-key", "NHN_ALIMTALK_APPKEY=legacy-key")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(AlimTalkProperties.class).appKey()).isEqualTo("canonical-key");
                    assertThat(context.getBean(NhnAlimtalkProperties.class).getAppKey()).isEqualTo("canonical-key");
                });
    }

    @Test
    void localDefaultsKeepAdminDisabledAndUseLoggingForProgressNotifications() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(NhnAlimtalkProperties.class).isEnabled()).isFalse();
            assertThat(context.getBean(AlimTalkSender.class)).isInstanceOf(LoggingAlimTalkSender.class);
            assertThat(context.getBean(AlimTalkProperties.class).dailyLimit()).isEqualTo(500);
        });
    }
}
