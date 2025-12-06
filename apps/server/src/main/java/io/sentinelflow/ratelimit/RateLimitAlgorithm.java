package io.sentinelflow.ratelimit;

/** How a limit counts. */
public enum RateLimitAlgorithm {

    /** Holds {@code capacity} tokens, and {@code refillRate} come back per second. Short bursts are fine. */
    TOKEN_BUCKET(0),

    /** At most {@code capacity} within the last window, wherever you start to count. */
    SLIDING_WINDOW(1),

    /** At most {@code capacity} per window. Starts again with each full minute, hour or day. */
    FIXED_WINDOW(60),

    /** Fills with each request and drains by {@code refillRate} per second. Never makes anybody wait. */
    LEAKY_BUCKET(0),

    /** Several limits for one request. */
    COMPOSITE(0);

    private final int usualWindowSeconds;

    RateLimitAlgorithm(int usualWindowSeconds) {
        this.usualWindowSeconds = usualWindowSeconds;
    }

    /** Whether it counts in windows and ignores the refill rate. */
    public boolean hasWindow() {
        return usualWindowSeconds > 0;
    }

    /** @param windowSeconds null for the usual length. 0 for algorithms without windows */
    long windowMs(Integer windowSeconds) {
        return (hasWindow() && windowSeconds != null && windowSeconds > 0 ? windowSeconds : usualWindowSeconds) * 1000L;
    }
}
