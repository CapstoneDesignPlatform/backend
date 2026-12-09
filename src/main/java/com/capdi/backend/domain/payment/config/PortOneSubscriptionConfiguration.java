package com.capdi.backend.domain.payment.config;

import com.capdi.backend.domain.payment.gateway.portone.PortOneProxyConfiguration;
import com.capdi.backend.domain.payment.gateway.portone.PortOneSettings;
import com.capdi.backend.domain.payment.gateway.portone.PortOneTransport;
import com.capdi.backend.domain.subscription.gateway.PortOneV2SubscriptionPgClient;
import com.capdi.backend.domain.subscription.gateway.SubscriptionPgClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.time.Duration;

/** Independently opt-in subscription adapter; the general checkout Provider can remain disabled. */
@Configuration
public class PortOneSubscriptionConfiguration {
    @Bean
    @ConditionalOnProperty(prefix="subscription.portone", name="enabled", havingValue="true")
    SubscriptionPgClient portOneV2SubscriptionPgClient(Environment env, ObjectMapper mapper) {
        if (!env.getProperty("subscription.portone.sandbox-approved",Boolean.class,false)
                || !"SANDBOX".equals(env.getProperty("subscription.portone.environment","DISABLED")))
            throw new IllegalArgumentException("PortOne subscription requires approved SANDBOX configuration");
        String storeId=env.getProperty("payment.portone.store-id");
        String channelKey=env.getProperty("subscription.portone.channel-key");
        String secret=PortOneSecretFiles.resolve(env,"api-secret");
        long timeoutMs=env.getProperty("subscription.portone.timeout-ms",Long.class,60000L);
        if (timeoutMs<1000 || timeoutMs>120000) throw new IllegalArgumentException("PortOne subscription timeout invalid");
        // This selector accepts only api.portone.io:443 and has no DIRECT fallback.
        var proxy=PortOneProxyConfiguration.selector(env,"payment.portone",true);
        return new PortOneV2SubscriptionPgClient(true,storeId,channelKey,
                env.getProperty("payment.portone.merchant-id"),secret,Duration.ofMillis(timeoutMs),
                new PortOneTransport.Jdk(proxy),mapper);
    }
}
