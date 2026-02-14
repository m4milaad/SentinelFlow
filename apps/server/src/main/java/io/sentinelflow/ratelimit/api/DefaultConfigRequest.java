package io.sentinelflow.ratelimit.api;

import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import jakarta.validation.constraints.Min;

public class DefaultConfigRequest {
    @Min(1)
    private Integer capacity;
    @Min(1)
    private Integer refillRate;
    @Min(1000)
    private Long cleanupIntervalMs;
    private RateLimitAlgorithm algorithm;
    private Boolean testMode;
    @Min(1)
    private Integer windowSeconds;

    public DefaultConfigRequest() {}

    public DefaultConfigRequest(Integer capacity, Integer refillRate, Long cleanupIntervalMs) {
        this.capacity = capacity;
        this.refillRate = refillRate;
        this.cleanupIntervalMs = cleanupIntervalMs;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public Integer getRefillRate() {
        return refillRate;
    }

    public void setRefillRate(Integer refillRate) {
        this.refillRate = refillRate;
    }

    public RateLimitAlgorithm getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(RateLimitAlgorithm algorithm) {
        this.algorithm = algorithm;
    }

    public Boolean getTestMode() {
        return testMode;
    }

    public void setTestMode(Boolean testMode) {
        this.testMode = testMode;
    }

    public Integer getWindowSeconds() {
        return windowSeconds;
    }

    public void setWindowSeconds(Integer windowSeconds) {
        this.windowSeconds = windowSeconds;
    }

    public Long getCleanupIntervalMs() {
        return cleanupIntervalMs;
    }

    public void setCleanupIntervalMs(Long cleanupIntervalMs) {
        this.cleanupIntervalMs = cleanupIntervalMs;
    }
}