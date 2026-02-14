package io.sentinelflow.ratelimit.api;

import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.RateLimitConfig;

/**
 * Response model for admin limit operations.
 */
public class AdminLimitResponse {
    private final String key;
    private final int capacity;
    private final int refillRate;
    private final long cleanupIntervalMs;
    private final RateLimitAlgorithm algorithm;
    private final boolean testMode;
    private final Integer windowSeconds;

    public AdminLimitResponse(String key, RateLimitConfig config) {
        this.key = key;
        this.capacity = config.getCapacity();
        this.refillRate = config.getRefillRate();
        this.cleanupIntervalMs = config.getCleanupIntervalMs();
        this.algorithm = config.getAlgorithm();
        this.testMode = config.isTestMode();
        this.windowSeconds = config.getWindowSeconds();
    }

    public Integer getWindowSeconds() {
        return windowSeconds;
    }

    public boolean isTestMode() {
        return testMode;
    }

    public String getKey() {
        return key;
    }

    public int getCapacity() {
        return capacity;
    }

    public int getRefillRate() {
        return refillRate;
    }

    public long getCleanupIntervalMs() {
        return cleanupIntervalMs;
    }

    public RateLimitAlgorithm getAlgorithm() {
        return algorithm;
    }
}