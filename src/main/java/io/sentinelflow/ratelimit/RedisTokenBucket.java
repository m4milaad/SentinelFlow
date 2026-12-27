package io.sentinelflow.ratelimit;

import org.springframework.data.redis.core.RedisTemplate;

/** A token bucket shared through Redis. */
public class RedisTokenBucket extends RedisRateLimiter {

    public RedisTokenBucket(String key, int capacity, int refillRate, RedisTemplate<String, Object> redisTemplate) {
        super(redisTemplate, new RedisLimit(key, RateLimitAlgorithm.TOKEN_BUCKET, capacity, refillRate, 1));
    }
}
