package io.sentinelflow.adaptive;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param minConfidenceThreshold rules that are less sure than this are not used
 * @param maxAdjustmentFactor    2 means at most double and at least half of the configured limit
 */
@ConfigurationProperties("ratelimiter.adaptive")
public record AdaptiveSettings(
    @DefaultValue("false") boolean enabled,
    @DefaultValue("300000") long evaluationIntervalMs,
    @DefaultValue("0.7") double minConfidenceThreshold,
    @DefaultValue("2.0") double maxAdjustmentFactor,
    @DefaultValue("10") int minCapacity,
    @DefaultValue("100000") int maxCapacity) {
}
