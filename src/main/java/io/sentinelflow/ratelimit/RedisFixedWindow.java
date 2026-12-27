package io.sentinelflow.ratelimit;

import org.springframework.data.redis.core.RedisTemplate;

/** A fixed window shared through Redis. Windows start at the same moment for every key. */
public class RedisFixedWindow extends RedisRateLimiter {

    private final long windowDurationMs;

    public RedisFixedWindow(String key, int capacity, int refillRate, RedisTemplate<String, Object> redisTemplate) {
        this(key, capacity, refillRate, RedisLimit.FIXED_WINDOW_MS, redisTemplate);
    }

    public RedisFixedWindow(String key, int capacity, int refillRate, long windowDurationMs,
                            RedisTemplate<String, Object> redisTemplate) {
        super(redisTemplate, new RedisLimit(key, RateLimitAlgorithm.FIXED_WINDOW, capacity, refillRate,
            windowDurationMs, 1));
        this.windowDurationMs = windowDurationMs;
    }

    /** Get the time remaining in current window. */
    public long getWindowTimeRemaining() {
        return windowDurationMs - System.currentTimeMillis() % windowDurationMs;
    }
}
