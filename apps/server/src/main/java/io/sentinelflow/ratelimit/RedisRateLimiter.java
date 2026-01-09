package io.sentinelflow.ratelimit;

import org.springframework.data.redis.core.RedisTemplate;

import java.util.List;

/**
 * A rate limiter with its state in Redis, shared by every instance. Several limits must all have room.
 */
class RedisRateLimiter implements RateLimiter {

    private final RedisTemplate<String, Object> redisTemplate;
    private final List<RedisLimit> limits;

    RedisRateLimiter(RedisTemplate<String, Object> redisTemplate, RedisLimit... limits) {
        this.redisTemplate = redisTemplate;
        this.limits = List.of(limits);
    }

    @Override
    public LimitResult check(int tokens, boolean charge) {
        return RedisLimit.check(redisTemplate, limits, CombinationLogic.ALL_MUST_PASS, tokens, charge).overall();
    }

    @Override
    public int getCapacity() {
        return limits.stream().mapToInt(RedisLimit::capacity).min().orElseThrow();
    }
}
