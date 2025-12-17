package io.sentinelflow.ratelimit;

import java.util.function.LongSupplier;

/**
 * Tokens that are taken and drain away at a steady rate, up to {@code capacity}. The token bucket and the leaky
 * bucket are this one meter, seen from its two ends.
 *
 * <p>It counts in thousandths of a token, of which every millisecond gives back a whole number, so no rounding
 * makes an announced wait too short. check-limits.lua does the same.
 */
abstract class SteadyRate implements RateLimiter {

    private final int capacity;
    private final double tokensPerSecond;
    private final LongSupplier clock;
    private double used; // thousandths of a token
    private long changedAt;

    SteadyRate(int capacity, double tokensPerSecond, LongSupplier clock) {
        this.capacity = capacity;
        this.tokensPerSecond = tokensPerSecond;
        this.clock = clock;
    }

    @Override
    public synchronized LimitResult check(int tokens, boolean charge) {
        long now = clock.getAsLong();
        double free = capacity * 1000.0 - Math.max(0, used - Math.max(0, now - changedAt) * tokensPerSecond);
        double wanted = tokens * 1000.0;
        boolean allowed = tokens > 0 && wanted <= free;
        if (allowed && charge) {
            free -= wanted;
            used = capacity * 1000.0 - free;
            changedAt = Math.max(changedAt, now);
        }
        // Nothing drains while the clock is behind the last charge, so the waits include that time
        return LimitResult.ofRate(allowed, tokens, capacity, free, tokensPerSecond, Math.max(0, changedAt - now));
    }

    @Override
    public int getCapacity() {
        return capacity;
    }
}
