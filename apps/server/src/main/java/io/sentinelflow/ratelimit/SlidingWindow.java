package io.sentinelflow.ratelimit;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * At most {@code capacity} tokens within the last window, wherever you start to count.
 *
 * <p>Tokens of the same 60th of the window are remembered together, so a window of a month needs no more memory than
 * one of a second. They leave together with the newest of them: a token can come back up to a 60th of the window
 * late, but the limit is never exceeded. check-limits.lua does the same.
 */
public class SlidingWindow implements RateLimiter {

    static final int SLICES = 60;

    private static final class Slice {
        private long newest;
        private int tokens;
    }

    private final int capacity;
    private final long windowMs;
    private final LongSupplier clock;
    private final Deque<Slice> slices = new ArrayDeque<>();
    private int used;

    public SlidingWindow(int capacity, int refillRate) {
        this(capacity, refillRate, RateLimitAlgorithm.SLIDING_WINDOW.windowMs(null));
    }

    public SlidingWindow(int capacity, int refillRate, long windowMs) {
        this(capacity, refillRate, windowMs, System::currentTimeMillis);
    }

    SlidingWindow(int capacity, int refillRate, long windowMs, LongSupplier clock) {
        this.capacity = capacity;
        this.windowMs = windowMs;
        this.clock = clock;
    }

    @Override
    public synchronized LimitResult check(int tokens, boolean charge) {
        long now = forgetWhatLeft();
        boolean allowed = tokens > 0 && tokens <= capacity - used;
        if (allowed && charge) {
            remember(tokens, now);
        }
        int free = Math.max(0, capacity - used);
        return new LimitResult(allowed, capacity, free, allowed || tokens <= 0 ? 0 : untilFree(tokens - free, now),
            slices.isEmpty() ? 0 : slices.getLast().newest + windowMs - now);
    }

    private long forgetWhatLeft() {
        long now = clock.getAsLong();
        while (!slices.isEmpty() && slices.getFirst().newest < now - windowMs) {
            used -= slices.removeFirst().tokens;
        }
        return now;
    }

    private void remember(int tokens, long now) {
        // Not equal but at most: a clock that was set back must not open new slices
        if (slices.isEmpty() || now * SLICES / windowMs > slices.getLast().newest * SLICES / windowMs) {
            slices.addLast(new Slice());
        }
        Slice slice = slices.getLast();
        slice.newest = Math.max(slice.newest, now);
        slice.tokens += tokens;
        used += tokens;
    }

    /** The oldest slices leave first, so add them up until enough has left. */
    private long untilFree(int missing, long now) {
        int left = 0;
        for (Slice slice : slices) {
            left += slice.tokens;
            if (left >= missing) {
                return slice.newest + windowMs - now + 1;
            }
        }
        return -1;
    }

    synchronized int sliceCount() {
        return slices.size();
    }

    public int getCurrentUsage() {
        return capacity - getCurrentTokens();
    }

    @Override
    public int getCapacity() {
        return capacity;
    }

    // resetAfterMs is already 0 in the last millisecond, when the newest slice still counts
    @Override
    public synchronized boolean isUnused() {
        forgetWhatLeft();
        return slices.isEmpty();
    }

    public long getWindowSizeMs() {
        return windowMs;
    }
}
