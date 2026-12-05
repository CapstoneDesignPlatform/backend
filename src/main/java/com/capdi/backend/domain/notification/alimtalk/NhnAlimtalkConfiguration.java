package com.capdi.backend.domain.notification.alimtalk;

import com.capdi.backend.domain.notification.alimtalk.client.JdkNhnAlimtalkClient;
import com.capdi.backend.domain.notification.alimtalk.client.NhnAlimtalkClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(NhnAlimtalkProperties.class)
public class NhnAlimtalkConfiguration {
    @Bean
    NhnAlimtalkClient nhnAlimtalkClient(NhnAlimtalkProperties properties, ObjectMapper mapper) {
        return new JdkNhnAlimtalkClient(properties, mapper);
    }

    @Bean
    NhnAlimtalkNotificationService nhnAlimtalkNotificationService(NhnAlimtalkProperties properties,
                                                                    NhnAlimtalkClient client) {
        return new NhnAlimtalkNotificationService(properties, client);
    }
}
