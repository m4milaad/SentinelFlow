package io.sentinelflow.ratelimit;

import java.util.function.LongSupplier;

/**
 * At most {@code capacity} tokens in each window. Windows start at the same moments for every key and instance:
 * with each full minute, hour, or day in UTC.
 */
public class FixedWindow implements RateLimiter {

    private final int capacity;
    private final long windowMs;
    private final LongSupplier clock;
    private long windowStart;
    private int used;

    public FixedWindow(int capacity, int refillRate) {
        this(capacity, refillRate, RateLimitAlgorithm.FIXED_WINDOW.windowMs(null));
    }

    public FixedWindow(int capacity, int refillRate, long windowMs) {
        this(capacity, refillRate, windowMs, System::currentTimeMillis);
    }

    FixedWindow(int capacity, int refillRate, long windowMs, LongSupplier clock) {
        this.capacity = capacity;
        this.windowMs = windowMs;
        this.clock = clock;
    }

    @Override
    public synchronized LimitResult check(int tokens, boolean charge) {
        long now = clock.getAsLong();
        long start = windowAt(now);
        int taken = start > windowStart ? 0 : used;
        boolean allowed = tokens > 0 && tokens <= capacity - taken;
        if (allowed && charge) { // only a charge moves the window, so a look is not remembered if the clock goes back
            windowStart = start;
            taken += tokens;
            used = taken;
        }
        long untilNext = start + windowMs - now;
        long wait = allowed || tokens <= 0 ? 0 : untilNext;
        return new LimitResult(allowed, capacity, capacity - taken, tokens > capacity ? -1 : wait,
            taken > 0 ? untilNext : 0);
    }

    /** The window to count in, never one before the last that was charged. */
    private long windowAt(long now) {
        return Math.max(windowStart, now / windowMs * windowMs);
    }

    public int getCurrentUsage() {
        return capacity - getCurrentTokens();
    }

    @Override
    public int getCapacity() {
        return capacity;
    }

    public long getWindowDurationMs() {
        return windowMs;
    }

    public synchronized long getWindowTimeRemaining() {
        long now = clock.getAsLong();
        return windowAt(now) + windowMs - now;
    }
}
