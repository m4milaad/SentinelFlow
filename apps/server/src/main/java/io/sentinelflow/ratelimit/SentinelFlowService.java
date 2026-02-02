package io.sentinelflow.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * SentinelFlow service that uses Redis as primary backend
 * and answers as configured in {@code ratelimiter.redis.on-failure} when Redis is unavailable.
 */
@Service
@Primary
@ConditionalOnProperty(name = "ratelimiter.redis.enabled", havingValue = "true", matchIfMissing = true)
public class SentinelFlowService {

    private static final Logger logger = LoggerFactory.getLogger(SentinelFlowService.class);
    
    private final ConfigurationResolver configurationResolver;
    private final RateLimiterBackend primaryBackend;
    private final RateLimiterBackend fallbackBackend;

    /** What to answer while Redis cannot be reached. */
    public enum OnRedisFailure {
        /** Every instance limits on its own, in memory. */
        LOCAL(InMemoryRateLimiterBackend::new),
        /** Allow every request. */
        ALLOW(() -> new SameAnswerBackend(true)),
        /** Refuse every request. */
        BLOCK(() -> new SameAnswerBackend(false));

        private final Supplier<RateLimiterBackend> backend;

        OnRedisFailure(Supplier<RateLimiterBackend> backend) {
            this.backend = backend;
        }
    }

    /** After a Redis failure, wait this long before one request tries it again. */
    static final long RETRY_MS = 5000;
    private static final long RETRY_NANOS = TimeUnit.MILLISECONDS.toNanos(RETRY_MS);
    private final AtomicLong retryPrimaryAt = new AtomicLong(); // 0 = Redis is fine
    private final LongSupplier nanoTime;
    
    @Autowired
    public SentinelFlowService(
            ConfigurationResolver configurationResolver,
            RedisTemplate<String, Object> redisTemplate,
            @Value("${ratelimiter.redis.on-failure:LOCAL}") OnRedisFailure onFailure) {
        this(configurationResolver, new RedisRateLimiterBackend(redisTemplate), onFailure.backend.get());
    }

    public SentinelFlowService(ConfigurationResolver configurationResolver, RedisTemplate<String, Object> redisTemplate) {
        this(configurationResolver, redisTemplate, OnRedisFailure.LOCAL);
    }
    
    // Constructor for testing
    public SentinelFlowService(
            ConfigurationResolver configurationResolver,
            RateLimiterBackend primaryBackend,
            RateLimiterBackend fallbackBackend) {
        this(configurationResolver, primaryBackend, fallbackBackend, System::nanoTime);
    }

    SentinelFlowService(ConfigurationResolver configurationResolver, RateLimiterBackend primaryBackend,
                        RateLimiterBackend fallbackBackend, LongSupplier nanoTime) {
        this.configurationResolver = configurationResolver;
        this.primaryBackend = primaryBackend;
        this.fallbackBackend = fallbackBackend;
        this.nanoTime = nanoTime;
    }
    
    public boolean isAllowed(String key, int tokens) {
        return tokens > 0 && check(key, tokens, configurationResolver.resolveConfig(key)).allowed();
    }

    /** What is left and how long to wait. A request that cannot be checked at all is refused. */
    public LimitResult check(String key, int tokens, RateLimitConfig config) {
        try {
            return withBackend(backend -> backend.getRateLimiter(key, config).check(tokens, true));
        } catch (RuntimeException e) {
            logger.error("Rate limit check failed, denying key {}", key, e);
            return LimitResult.refused(config.getCapacity(), RETRY_MS);
        }
    }

    /**
     * Run an operation against Redis, or against its replacement while Redis is failing.
     */
    public <T> T withBackend(Function<RateLimiterBackend, T> operation) {
        long retryAt = retryPrimaryAt.get();
        long probe = 0; // set when this request is the one that tries a failed Redis again
        if (retryAt != 0) {
            long now = nanoTime.getAsLong();
            probe = now + RETRY_NANOS;
            if (now - retryAt < 0 || !retryPrimaryAt.compareAndSet(retryAt, probe)) {
                return operation.apply(fallbackBackend);
            }
        }
        try {
            T result = operation.apply(primaryBackend);
            // Only the probe ends an outage: a late answer to an older request says nothing about Redis now
            if (probe != 0 && retryPrimaryAt.compareAndSet(probe, 0)) {
                logger.info("Redis is back, using shared limits again");
            }
            return result;
        } catch (RuntimeException e) {
            long next = nanoTime.getAsLong() + RETRY_NANOS;
            if (probe != 0) {
                retryPrimaryAt.compareAndSet(probe, next);
            } else if (retryPrimaryAt.compareAndSet(0, next)) {
                logger.warn("Redis failed, using {} until it recovers", fallbackBackend.getClass().getSimpleName(), e);
            }
            return operation.apply(fallbackBackend);
        }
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
