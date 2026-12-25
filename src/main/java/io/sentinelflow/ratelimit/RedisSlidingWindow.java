package io.sentinelflow.ratelimit;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

/**
 * Redis-based distributed sliding window, with the same one second window as {@link SlidingWindow}.
 */
public class RedisSlidingWindow implements RateLimiter {

    private static final RedisScript<List<Object>> SCRIPT = RedisScriptResultTypes.load("scripts/sliding-window.lua");
    private static final long WINDOW_MS = 1000;

    private final String key;
    private final int capacity;
    private final int refillRate; // For interface compatibility
    private final RedisTemplate<String, Object> redisTemplate;

    public RedisSlidingWindow(String key, int capacity, int refillRate, RedisTemplate<String, Object> redisTemplate) {
        this.key = key;
        this.capacity = capacity;
        this.refillRate = refillRate;
        this.redisTemplate = redisTemplate;
    }

    @Override
    public boolean tryConsume(int tokens) {
        return tokens > 0 && execute(tokens, 0) == 1;
    }

    @Override
    public int getCurrentTokens() {
        return execute(0, 1);
    }

    private int execute(int tokens, int resultIndex) {
        List<Object> result = redisTemplate.execute(
            SCRIPT, List.of(key), capacity, WINDOW_MS, tokens, System.currentTimeMillis());
        if (result == null || result.isEmpty()) {
            throw new IllegalStateException("Empty reply from Redis");
        }
        return ((Number) result.get(resultIndex)).intValue();
    }

    @Override
    public int getCapacity() {
        return capacity;
    }

    @Override
    public int getRefillRate() {
        return refillRate;
    }

    @Override
    public long getLastRefillTime() {
        return System.currentTimeMillis();
    }
}
