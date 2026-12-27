package io.sentinelflow.ratelimit;

import java.util.Deque;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sliding window rate limiter implementation.
 * Tracks requests within a fixed time window and allows requests
 * if they don't exceed the configured capacity within that window.
 */
public class SlidingWindow implements RateLimiter {
    
    private final int capacity;
    private final int refillRate; // For interface compatibility - represents requests per second
    private final long windowSizeMs;
    private final Deque<RequestRecord> requests;
    private final AtomicInteger currentCount;
    
    private static class RequestRecord {
        final long timestamp;
        final int tokens;
        
        RequestRecord(long timestamp, int tokens) {
            this.timestamp = timestamp;
            this.tokens = tokens;
        }
    }
    
    public SlidingWindow(int capacity, int refillRate) {
        this.capacity = capacity;
        this.refillRate = refillRate;
        this.windowSizeMs = 1000; // 1 second window - can be made configurable later
        this.requests = new ConcurrentLinkedDeque<>();
        this.currentCount = new AtomicInteger(0);
    }
    
    @Override
    public synchronized LimitResult check(int tokens, boolean charge) {
        long currentTime = System.currentTimeMillis();
        cleanupExpiredRequests(currentTime);

        boolean allowed = tokens > 0 && currentCount.get() + tokens <= capacity;
        if (allowed && charge) {
            requests.addLast(new RequestRecord(currentTime, tokens));
            currentCount.addAndGet(tokens);
        }
        int free = Math.max(0, capacity - currentCount.get());
        return new LimitResult(allowed, capacity, free, allowed ? 0 : timeUntilFree(tokens - free, tokens, currentTime),
            free < capacity ? windowSizeMs : 0);
    }

    /** The oldest requests leave the window first, so add them up until enough has left. */
    private long timeUntilFree(int missing, int tokens, long currentTime) {
        if (tokens <= 0) {
            return 0;
        }
        for (RequestRecord request : requests) {
            missing -= request.tokens;
            if (missing <= 0) {
                return request.timestamp + windowSizeMs - currentTime + 1;
            }
        }
        return -1;
    }

    /**
     * Remove requests that are outside the sliding window.
     */
    private void cleanupExpiredRequests(long currentTime) {
        long windowStart = currentTime - windowSizeMs;
        
        while (!requests.isEmpty() && requests.peekFirst().timestamp < windowStart) {
            RequestRecord expired = requests.removeFirst();
            currentCount.addAndGet(-expired.tokens);
        }
    }
    
    /**
     * Get current number of tokens consumed in the window.
     * This is equivalent to getCurrentTokens() in TokenBucket but inverted
     * (shows used rather than available).
     */
    @Override
    public int getCurrentTokens() {
        long currentTime = System.currentTimeMillis();
        synchronized (this) {
            cleanupExpiredRequests(currentTime);
            return Math.max(0, capacity - currentCount.get());
        }
    }
    
    /**
     * Get the maximum capacity.
     */
    @Override
    public int getCapacity() {
        return capacity;
    }
    
    /**
     * Get the refill rate (for compatibility).
     */
    @Override
    public int getRefillRate() {
        return refillRate;
    }
    
    /**
     * Get the window size in milliseconds.
     */
    public long getWindowSizeMs() {
        return windowSizeMs;
    }
    
    /**
     * Get current usage within the window.
     */
    public int getCurrentUsage() {
        long currentTime = System.currentTimeMillis();
        synchronized (this) {
            cleanupExpiredRequests(currentTime);
            return currentCount.get();
        }
    }
    
    /**
     * For compatibility with TokenBucket interface.
     * Returns the last cleanup time as current time.
     */
    @Override
    public long getLastRefillTime() {
        return System.currentTimeMillis();
    }
}