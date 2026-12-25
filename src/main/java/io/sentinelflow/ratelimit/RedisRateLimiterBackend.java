package io.sentinelflow.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.dao.DataAccessException;

import java.util.ArrayList;
import java.util.List;

/**
 * Redis-based sentinelflow backend.
 * Uses Redis for shared state across multiple application instances.
 */
public class RedisRateLimiterBackend implements RateLimiterBackend {

    private static final Logger logger = LoggerFactory.getLogger(RedisRateLimiterBackend.class);
    
    private final RedisTemplate<String, Object> redisTemplate;
    private final String keyPrefix;
    
    public RedisRateLimiterBackend(RedisTemplate<String, Object> redisTemplate) {
        this(redisTemplate, "rate_limit:");
    }
    
    public RedisRateLimiterBackend(RedisTemplate<String, Object> redisTemplate, String keyPrefix) {
        this.redisTemplate = redisTemplate;
        this.keyPrefix = keyPrefix;
    }
    
    @Override
    public RateLimiter getRateLimiter(String key, RateLimitConfig config) {
        // Each algorithm stores a different structure, so switching algorithms starts from a fresh key
        String redisKey = redisKey(key, config.getAlgorithm());
        int capacity = config.getCapacity();
        int refillRate = config.getRefillRate();

        switch (config.getAlgorithm()) {
            case TOKEN_BUCKET:
                return new RedisTokenBucket(redisKey, capacity, refillRate, redisTemplate);
            case SLIDING_WINDOW:
                return new RedisSlidingWindow(redisKey, capacity, refillRate, redisTemplate);
            case FIXED_WINDOW:
                return new RedisFixedWindow(redisKey, capacity, refillRate, redisTemplate);
            case LEAKY_BUCKET:
                return new RedisLeakyBucket(redisKey, redisTemplate, capacity, refillRate, 5000);
            case COMPOSITE:
                return CompositeRateLimiter.standard(capacity,
                    new RedisTokenBucket(redisKey + ":tokens", capacity, refillRate, redisTemplate),
                    windowCapacity -> new RedisSlidingWindow(redisKey + ":window", windowCapacity, refillRate, redisTemplate));
            default:
                throw new IllegalArgumentException("Unknown algorithm: " + config.getAlgorithm());
        }
    }

    private String redisKey(String key, RateLimitAlgorithm algorithm) {
        return keyPrefix + algorithm + ":" + key;
    }

    @Override
    public boolean remove(String key) {
        List<String> keys = new ArrayList<>();
        List<String> components = new ArrayList<>();
        for (RateLimitAlgorithm algorithm : RateLimitAlgorithm.values()) {
            keys.add(redisKey(key, algorithm));
            components.add(redisKey(RateLimiterBackend.componentPrefix(key), algorithm));
        }
        keys.add(redisKey(key, RateLimitAlgorithm.COMPOSITE) + ":tokens");
        keys.add(redisKey(key, RateLimitAlgorithm.COMPOSITE) + ":window");
        // shortcut: walks all limits, fine for an operator's action. Keep an index if checks ever remove keys
        try (Cursor<String> stored = scan()) {
            stored.stream().filter(name -> components.stream().anyMatch(name::startsWith)).forEach(keys::add);
        }
        Long removed = redisTemplate.delete(keys);
        return removed != null && removed > 0;
    }
    
    @Override
    public boolean isAvailable() {
        try {
            // Simple ping to check Redis connectivity
            redisTemplate.execute((org.springframework.data.redis.core.RedisCallback<Void>) connection -> {
                connection.ping();
                return null;
            });
            return true;
        } catch (Exception e) {
            return false;
        }
    }
    
    @Override
    public void clear() {
        try {
            List<String> batch = new ArrayList<>();
            try (Cursor<String> keys = scan()) {
                while (keys.hasNext()) {
                    batch.add(keys.next());
                    if (batch.size() == 1000) {
                        redisTemplate.delete(batch);
                        batch.clear();
                    }
                }
            }
            if (!batch.isEmpty()) {
                redisTemplate.delete(batch);
            }
        } catch (Exception e) {
            logger.warn("Could not clear rate limits in Redis: {}", e.getMessage());
        }
    }
    
    @Override
    public int getActiveCount() {
        try {
            try (Cursor<String> keys = scan()) {
                return (int) keys.stream().count();
            }
        } catch (Exception e) {
            return 0;
        }
    }

    /** SCAN instead of KEYS, which would block Redis for everyone while it walks a large database. */
    private Cursor<String> scan() {
        return redisTemplate.scan(ScanOptions.scanOptions().match(keyPrefix + "*").count(1000).build());
    }
}
