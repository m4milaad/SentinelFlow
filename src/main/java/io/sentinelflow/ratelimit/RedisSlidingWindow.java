package io.sentinelflow.ratelimit;

import org.springframework.data.redis.core.RedisTemplate;

/** A sliding window shared through Redis, with the same one second window as {@link SlidingWindow}. */
public class RedisSlidingWindow extends RedisRateLimiter {

    public RedisSlidingWindow(String key, int capacity, int refillRate, RedisTemplate<String, Object> redisTemplate) {
        super(redisTemplate, new RedisLimit(key, RateLimitAlgorithm.SLIDING_WINDOW, capacity, refillRate, 1));
    }
}
