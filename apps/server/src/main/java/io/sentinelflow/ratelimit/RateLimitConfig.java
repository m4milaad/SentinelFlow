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
    private final Integer windowSeconds;

    public RateLimitConfig(int capacity, int refillRate, long cleanupIntervalMs, RateLimitAlgorithm algorithm) {
        this(capacity, refillRate, cleanupIntervalMs, algorithm, false);
    }

    /** @param testMode count and report, but let requests over the limit pass */
    public RateLimitConfig(int capacity, int refillRate, long cleanupIntervalMs, RateLimitAlgorithm algorithm,
                           boolean testMode) {
        this(capacity, refillRate, cleanupIntervalMs, algorithm, testMode, null);
    }

    /** @param windowSeconds for the algorithms with windows. Null for their usual length */
    public RateLimitConfig(int capacity, int refillRate, long cleanupIntervalMs, RateLimitAlgorithm algorithm,
                           boolean testMode, Integer windowSeconds) {
        this.capacity = capacity;
        this.refillRate = refillRate;
        this.cleanupIntervalMs = cleanupIntervalMs;
        this.algorithm = algorithm;
        this.testMode = testMode;
        this.windowSeconds = windowSeconds;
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
                                    @JsonProperty("testMode") boolean testMode,
                                    @JsonProperty("windowSeconds") Integer windowSeconds) {
        return new RateLimitConfig(capacity, refillRate, cleanupIntervalMs != null ? cleanupIntervalMs : 60000,
            algorithm != null ? algorithm : RateLimitAlgorithm.TOKEN_BUCKET, testMode, windowSeconds);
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

    /** Null for the usual length. */
    public Integer getWindowSeconds() {
        return windowSeconds;
    }

    long windowMs() {
        return algorithm.windowMs(windowSeconds);
    }

    /** Whether the numbers make a limit. Windows do not need a refill rate. */
    public boolean makesSense() {
        return capacity > 0 && (refillRate > 0 || algorithm.hasWindow()) && (windowSeconds == null || windowSeconds > 0);
    }

    /** The window belongs to the algorithm, so another one starts with its usual length. */
    public RateLimitConfig withAlgorithm(RateLimitAlgorithm other) {
        return other == algorithm ? this
            : new RateLimitConfig(capacity, refillRate, cleanupIntervalMs, other, testMode);
    }

    public RateLimitConfig withLimits(int newCapacity, int newRefillRate) {
        return new RateLimitConfig(newCapacity, newRefillRate, cleanupIntervalMs, algorithm, testMode, windowSeconds);
    }

    @Override
    public String toString() {
        return "RateLimitConfig{" +
                "capacity=" + capacity +
                ", refillRate=" + refillRate +
                ", cleanupIntervalMs=" + cleanupIntervalMs +
                ", algorithm=" + algorithm +
                ", testMode=" + testMode +
                ", windowSeconds=" + windowSeconds +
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
               testMode == that.testMode &&
               java.util.Objects.equals(windowSeconds, that.windowSeconds);
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(capacity, refillRate, cleanupIntervalMs, algorithm, testMode, windowSeconds);
    }
}