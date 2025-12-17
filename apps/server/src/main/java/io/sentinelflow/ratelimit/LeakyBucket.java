package io.sentinelflow.ratelimit;

import java.util.function.LongSupplier;

/**
 * Fills with each request and drains by {@code leakRatePerSecond}. Answers at once: nothing waits in a queue.
 */
public class LeakyBucket extends SteadyRate {

    public LeakyBucket(int capacity, double leakRatePerSecond) {
        this(capacity, leakRatePerSecond, System::currentTimeMillis);
    }

    LeakyBucket(int capacity, double leakRatePerSecond, LongSupplier clock) {
        super(capacity, leakRatePerSecond, clock);
    }
}
