package io.sentinelflow.ratelimit;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Configuration for rate limiting parameters.
 */
public class RateLimitConfig {
    private final int capacity;
    private final int refillRate;
    private final long cleanupIntervalMs;
    private final RateLimitAlgorithm algorithm;
    private final boolean testMode;

    public RateLimitConfig(int capacity, int refillRate, long cleanupIntervalMs, RateLimitAlgorithm algorithm) {
        this(capacity, refillRate, cleanupIntervalMs, algorithm, false);
    }

    /** @param testMode count and report, but let requests over the limit pass */
    public RateLimitConfig(int capacity, int refillRate, long cleanupIntervalMs, RateLimitAlgorithm algorithm,
                           boolean testMode) {
        this.capacity = capacity;
        this.refillRate = refillRate;
        this.cleanupIntervalMs = cleanupIntervalMs;
        this.algorithm = algorithm;
        this.testMode = testMode;
    }

    public RateLimitConfig(int capacity, int refillRate, long cleanupIntervalMs) {
        this(capacity, refillRate, cleanupIntervalMs, RateLimitAlgorithm.TOKEN_BUCKET);
    }

    public RateLimitConfig(int capacity, int refillRate) {
        this(capacity, refillRate, 60000); // Default 60s cleanup interval
    }

    @JsonCreator
    static RateLimitConfig fromJson(@JsonProperty("capacity") int capacity,
                                    @JsonProperty("refillRate") int refillRate,
                                    @JsonProperty("cleanupIntervalMs") Long cleanupIntervalMs,
                                    @JsonProperty("algorithm") RateLimitAlgorithm algorithm,
                                    @JsonProperty("testMode") boolean testMode) {
        return new RateLimitConfig(capacity, refillRate, cleanupIntervalMs != null ? cleanupIntervalMs : 60000,
            algorithm != null ? algorithm : RateLimitAlgorithm.TOKEN_BUCKET, testMode);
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

    public boolean isTestMode() {
        return testMode;
    }

    public RateLimitConfig withLimits(int newCapacity, int newRefillRate) {
        return new RateLimitConfig(newCapacity, newRefillRate, cleanupIntervalMs, algorithm, testMode);
    }

    @Override
    public String toString() {
        return "RateLimitConfig{" +
                "capacity=" + capacity +
                ", refillRate=" + refillRate +
                ", cleanupIntervalMs=" + cleanupIntervalMs +
                ", algorithm=" + algorithm +
                ", testMode=" + testMode +
                '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        RateLimitConfig that = (RateLimitConfig) o;
        return capacity == that.capacity && 
               refillRate == that.refillRate && 
               cleanupIntervalMs == that.cleanupIntervalMs &&
               algorithm == that.algorithm &&
               testMode == that.testMode;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(capacity, refillRate, cleanupIntervalMs, algorithm, testMode);
    }
}