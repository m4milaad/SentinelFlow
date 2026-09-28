package io.sentinelflow.client;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@EnableConfigurationProperties(SentinelFlowProperties.class)
public class SentinelFlowAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    SentinelFlowClient sentinelFlowClient(SentinelFlowProperties properties) {
        String apiKey = properties.apiKey();
        return new SentinelFlowClient(properties.url(), apiKey == null || apiKey.isBlank() ? null : apiKey,
            properties.timeout(), properties.onFailure());
    }

    @Bean
    static RateLimitedPostProcessor rateLimitedPostProcessor(ObjectProvider<SentinelFlowClient> client) {
        return new RateLimitedPostProcessor(client::getObject);
    }
}
