package io.sentinelflow.ratelimit;

import io.sentinelflow.adaptive.AdaptiveLimits;
import io.sentinelflow.monitoring.MetricsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class RateLimiterService {

    private static final Logger logger = LoggerFactory.getLogger(RateLimiterService.class);

    private static final long VIOLATION_LOG_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10);

    private final ConfigurationResolver configurationResolver;
    private final LimiterStore<BucketHolder> store;
    private final MetricsService metricsService;
    private SentinelFlowService distributedService;
    private InMemoryRateLimiterBackend localBackend;
    private AdaptiveLimits adaptiveLimits;

    @Autowired
    public RateLimiterService(ConfigurationResolver configurationResolver,
                             RateLimiterConfiguration config,
                             MetricsService metricsService) {
        this.configurationResolver = configurationResolver;
        this.metricsService = metricsService;
        this.store = new LimiterStore<>("RateLimiter-Cleanup", config.getCleanupIntervalMs(), System::currentTimeMillis,
            LimiterStore.MAX_KEYS, this::newHolder, logger);
    }

    // Constructors for backward compatibility and testing
    public RateLimiterService() {
        this(DefaultConfiguration.RESOLVER, DefaultConfiguration.INSTANCE, null);
    }

    public RateLimiterService(ConfigurationResolver configurationResolver, RateLimiterConfiguration config) {
        this(configurationResolver, config, null); // No metrics for testing constructors
    }

    public RateLimiterService(int capacity, int refillRate) {
        this(capacity, refillRate, 60000); // Default 60s cleanup interval
    }

    public RateLimiterService(int capacity, int refillRate, long cleanupIntervalMs) {
        this(configuration(capacity, refillRate, cleanupIntervalMs));
    }

    private RateLimiterService(RateLimiterConfiguration config) {
        this(new ConfigurationResolver(config), config, null);
    }

    private static RateLimiterConfiguration configuration(int capacity, int refillRate, long cleanupIntervalMs) {
        RateLimiterConfiguration config = new RateLimiterConfiguration();
        config.setCapacity(capacity);
        config.setRefillRate(refillRate);
        config.setCleanupIntervalMs(cleanupIntervalMs);
        return config;
    }

    // Static holder for default configuration to avoid duplicate creation
    private static final class DefaultConfiguration {
        static final RateLimiterConfiguration INSTANCE = new RateLimiterConfiguration();
        static final ConfigurationResolver RESOLVER = new ConfigurationResolver(INSTANCE);
    }

    /** Keep the counters in Redis. Absent when ratelimiter.redis.enabled=false. */
    @Autowired(required = false)
    public void setDistributedService(SentinelFlowService distributedService) {
        this.distributedService = distributedService;
    }

    /** Holds the parts of composite limits when Redis is disabled. */
    @Autowired(required = false)
    public void setLocalBackend(InMemoryRateLimiterBackend localBackend) {
        this.localBackend = localBackend;
    }

    @Autowired(required = false)
    public void setAdaptiveLimits(AdaptiveLimits adaptiveLimits) {
        this.adaptiveLimits = adaptiveLimits;
    }

    /** The limits enforced for a key right now, including manual overrides and adaptive changes. */
    private RateLimitConfig effectiveConfig(String key) {
        RateLimitConfig config = configurationResolver.resolveConfig(key);
        return adaptiveLimits != null ? adaptiveLimits.applyTo(key, config) : config;
    }

    public boolean isAllowed(String key, int tokens) {
        return check(key, tokens).allowed();
    }

    /**
     * Check a key against the given limits instead of the ones configured for it.
     */
    public boolean isAllowed(String key, int tokens, RateLimitConfig config) {
        return check(key, tokens, config).allowed();
    }

    /** Like {@link #isAllowed(String, int)}, with what is left and how long to wait. */
    public LimitResult check(String key, int tokens) {
        return check(key, tokens, effectiveConfig(key));
    }

    /** Like {@link #isAllowed(String, int, RateLimitConfig)}, with what is left and how long to wait. */
    public LimitResult check(String key, int tokens, RateLimitConfig config) {
        if (tokens <= 0) {
            logger.warn("Invalid token request: key={}, tokens={}", key, tokens);
            return LimitResult.refused(config.getCapacity(), -1);
        }

        long startTime = System.nanoTime();
        BucketHolder holder = store.get(key, config);
        LimitResult result = distributedService != null
            ? distributedService.check(key, tokens, config)
            : holder.rateLimiter.check(tokens, true);
        if (config.isTestMode()) {
            result = result.inTestMode();
        }
        long processingTime = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime);

        if (result.allowed() && !result.wouldBlock()) {
            logger.debug("Rate limit ALLOWED: key={}, tokens_requested={}, remaining_tokens={}, processing_time_ms={}",
                    key, tokens, result.remaining(), processingTime);
        } else {
            logViolation(key, tokens, holder, result, processingTime);
        }

        if (metricsService != null) {
            metricsService.count(key, result);
        }
        return result;
    }

    /** One line per key and interval, so a flood of refused requests is not a flood of log lines. */
    private void logViolation(String key, int tokens, BucketHolder holder, LimitResult result, long processingTime) {
        long violations = holder.violations.incrementAndGet();
        long now = System.nanoTime();
        long nextLog = holder.nextViolationLog.get();
        if ((nextLog != 0 && now - nextLog < 0)
                || !holder.nextViolationLog.compareAndSet(nextLog, now + VIOLATION_LOG_INTERVAL_NANOS)) {
            return;
        }
        // Structured fields for log analysis, the message carries the same for people
        try (var _ = MDC.putCloseable("rate_limit_violation", "true");
             var _ = MDC.putCloseable("rate_limit_key", key);
             var _ = MDC.putCloseable("rate_limit_tokens_requested", String.valueOf(tokens));
             var _ = MDC.putCloseable("rate_limit_available_tokens", String.valueOf(result.remaining()))) {
            logger.warn("Rate limit VIOLATED{}: key={}, tokens_requested={}, available_tokens={}, capacity={}, refill_rate={}, violations={}, processing_time_ms={}",
                    result.wouldBlock() ? " (test mode, allowed)" : "", key, tokens, result.remaining(),
                    holder.config.getCapacity(), holder.config.getRefillRate(), violations, processingTime);
        }
    }

    private BucketHolder newHolder(String key, RateLimitConfig config, BucketHolder old) {
        logger.debug("Created new bucket for key={}, capacity={}, refillRate={}, algorithm={}",
                key, config.getCapacity(), config.getRefillRate(), config.getAlgorithm());
        // With Redis the holder only remembers that the key is in use
        return new BucketHolder(distributedService != null ? null : InMemoryRateLimiterBackend.createRateLimiter(
            config, old != null ? old.rateLimiter : null, System::currentTimeMillis), config);
    }

    // Public method for monitoring bucket count
    public int getBucketCount() {
        return store.size();
    }

    /**
     * Clear all buckets and configuration cache. Useful for configuration reloading.
     */
    public void clearBuckets() {
        store.clear();
        if (distributedService != null) {
            distributedService.clearAllBuckets();
        }
        if (localBackend != null) {
            localBackend.clear();
        }
        configurationResolver.clearCache();
    }

    /**
     * Get configuration for a specific key.
     * @param key the key to get configuration for
     * @return the configuration or null if not found
     */
    public RateLimitConfig getKeyConfiguration(String key) {
        return effectiveConfig(key);
    }

    /**
     * Remove a specific key's bucket and the parts of its composite limits.
     * @param key the key to remove
     * @return true if the key was removed, false if not found
     */
    public boolean removeKey(String key) {
        boolean removed = store.remove(key);
        if (distributedService != null) {
            removed |= distributedService.removeKey(key);
        }
        if (localBackend != null) {
            removed |= localBackend.remove(key);
        }
        return removed;
    }

    /**
     * Get all active keys with their statistics.
     * @return a list of key names with their stats
     */
    public java.util.List<String> getActiveKeys() {
        return new java.util.ArrayList<>(store.keys());
    }

    /**
     * Get statistics for all active keys.
     * @return a map of key to bucket holder for admin purposes
     */
    public java.util.Map<String, BucketHolder> getBucketHolders() {
        return store.snapshot();
    }

    /**
     * Get statistics for a specific active key.
     * @param key the key to get stats for
     * @return bucket holder or null if not found
     */
    public BucketHolder getBucketHolder(String key) {
        return store.find(key);
    }

    /**
     * Make BucketHolder accessible for admin operations.
     */
    public static class BucketHolder extends LimiterStore.Entry {
        final AtomicLong violations = new AtomicLong();
        final AtomicLong nextViolationLog = new AtomicLong();

        public BucketHolder(RateLimiter rateLimiter, RateLimitConfig config) {
            super(rateLimiter, config);
        }
        
        public RateLimitConfig getConfig() {
            return config;
        }

        public long getLastAccessTime() {
            return lastUsed;
        }
    }

    @PreDestroy
    public void shutdown() {
        store.close();
    }
}