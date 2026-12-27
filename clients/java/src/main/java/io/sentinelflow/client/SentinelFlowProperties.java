package io.sentinelflow.client;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * @param url       where the SentinelFlow server is
 * @param apiKey    sent with every check
 * @param timeout   how long a call may be held up at most
 * @param onFailure whether calls go through while the server gives no answer
 */
@ConfigurationProperties("sentinelflow")
public record SentinelFlowProperties(
        @DefaultValue("http://localhost:8080") String url,
        String apiKey,
        @DefaultValue("500ms") Duration timeout,
        @DefaultValue("ALLOW") SentinelFlowClient.OnFailure onFailure) {
}
