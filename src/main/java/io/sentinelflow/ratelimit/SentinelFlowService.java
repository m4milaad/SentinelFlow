package io.sentinelflow.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * SentinelFlow service that uses Redis as primary backend
 * with automatic fallback to in-memory when Redis is unavailable.
 */
@Service
@Primary
@ConditionalOnProperty(name = "ratelimiter.redis.enabled", havingValue = "true", matchIfMissing = true)
public class SentinelFlowService {

    private static final Logger logger = LoggerFactory.getLogger(SentinelFlowService.class);
    
    private final ConfigurationResolver configurationResolver;
    private final RateLimiterBackend primaryBackend;
    private final RateLimiterBackend fallbackBackend;
    private volatile boolean usingFallback = false;

    /** After a Redis failure, wait this long before one request tries it again. */
    private static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(5);
    private final AtomicLong retryPrimaryAt = new AtomicLong(); // 0 = Redis is fine
    
    @Autowired
    public SentinelFlowService(
            ConfigurationResolver configurationResolver,
            RedisTemplate<String, Object> redisTemplate) {
        this.configurationResolver = configurationResolver;
        this.primaryBackend = new RedisRateLimiterBackend(redisTemplate);
        this.fallbackBackend = new InMemoryRateLimiterBackend();
    }
    
    // Constructor for testing
    public SentinelFlowService(
            ConfigurationResolver configurationResolver,
            RateLimiterBackend primaryBackend,
            RateLimiterBackend fallbackBackend) {
        this.configurationResolver = configurationResolver;
        this.primaryBackend = primaryBackend;
        this.fallbackBackend = fallbackBackend;
    }
    
    public boolean isAllowed(String key, int tokens) {
        return tokens > 0 && isAllowed(key, tokens, configurationResolver.resolveConfig(key));
    }

    public boolean isAllowed(String key, int tokens, RateLimitConfig config) {
        if (tokens <= 0) {
            return false;
        }
        try {
            return withBackend(backend -> backend.getRateLimiter(key, config).tryConsume(tokens));
        } catch (RuntimeException e) {
            logger.error("Rate limit check failed, denying key {}", key, e);
            return false;
        }
    }

    /**
     * Run an operation against Redis, or against local memory while Redis is failing.
     */
    public <T> T withBackend(Function<RateLimiterBackend, T> operation) {
        long retryAt = retryPrimaryAt.get();
        long now = System.nanoTime();
        boolean tryPrimary = retryAt == 0
            || (now - retryAt >= 0 && retryPrimaryAt.compareAndSet(retryAt, now + RETRY_NANOS));
        if (tryPrimary) {
            try {
                T result = operation.apply(primaryBackend);
                if (usingFallback) {
                    logger.info("Redis is back, using shared limits again");
                    usingFallback = false;
                }
                retryPrimaryAt.set(0);
                return result;
            } catch (RuntimeException e) {
                if (!usingFallback) {
                    logger.warn("Redis failed, limiting per instance in memory until it recovers", e);
                }
                usingFallback = true;
                retryPrimaryAt.set(System.nanoTime() + RETRY_NANOS);
            }
        }
        return operation.apply(fallbackBackend);
    }

    /**
     * Forget the state of one key in every backend.
     *
     * @return whether there was any
     */
    public boolean removeKey(String key) {
        boolean removed = fallbackBackend.remove(key);
        try {
            return primaryBackend.remove(key) || removed;
        } catch (RuntimeException e) {
            logger.warn("Could not remove key {} from Redis: {}", key, e.getMessage());
            return removed;
        }
    }

    /**
     * Check if currently using Redis backend.
     */
    public boolean isUsingRedis() {
        return !usingFallback && primaryBackend.isAvailable();
    }
    
    /**
     * Check if currently using fallback backend.
     */
    public boolean isUsingFallback() {
        return usingFallback || !primaryBackend.isAvailable();
    }
    
    /**
     * Get the number of active rate limiters in current backend.
     */
    public int getActiveBucketCount() {
        return (isUsingFallback() ? fallbackBackend : primaryBackend).getActiveCount();
    }
    
    /**
     * Clear all rate limiters from all backends.
     */
    public void clearAllBuckets() {
        primaryBackend.clear();
        fallbackBackend.clear();
        configurationResolver.clearCache();
    }
    
    @PreDestroy
    public void shutdown() {
        if (fallbackBackend instanceof InMemoryRateLimiterBackend) {
            ((InMemoryRateLimiterBackend) fallbackBackend).shutdown();
        }
    }
}
