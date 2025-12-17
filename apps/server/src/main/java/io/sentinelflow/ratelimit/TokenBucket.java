package io.sentinelflow.ratelimit;

import java.util.function.LongSupplier;

/** Holds {@code capacity} tokens, and {@code refillRate} come back per second. */
public class TokenBucket extends SteadyRate {

    public TokenBucket(int capacity, int refillRate) {
        this(capacity, refillRate, System::currentTimeMillis);
    }

    TokenBucket(int capacity, int refillRate, LongSupplier clock) {
        super(capacity, refillRate, clock);
    }
}
