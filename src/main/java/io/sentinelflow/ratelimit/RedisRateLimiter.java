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

    private RedisLimit.Reply ask(int tokens, boolean charge) {
        return RedisLimit.check(redisTemplate, limits, CombinationLogic.ALL_MUST_PASS, tokens, charge);
    }

    @Override
    public LimitResult check(int tokens, boolean charge) {
        return ask(tokens, charge).result().overall();
    }

    @Override
    public int getCurrentTokens() {
        return check(0, false).remaining();
    }

    @Override
    public int getCapacity() {
        return limits.getFirst().capacity();
    }

    @Override
    public int getRefillRate() {
        return (int) Math.ceil(limits.getFirst().tokensPerSecond());
    }

    @Override
    public long getLastRefillTime() {
        return ask(0, false).changedAt().getFirst();
    }
}
