package io.sentinelflow.ratelimit;

import io.sentinelflow.adaptive.AdaptiveRateLimitEngine;
import io.sentinelflow.monitoring.MetricsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class RateLimiterService {

    private static final Logger logger = LoggerFactory.getLogger(RateLimiterService.class);

    private static final long VIOLATION_LOG_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10);

    private final ConfigurationResolver configurationResolver;
    private final long cleanupIntervalMs;
    private final ConcurrentMap<String, BucketHolder> buckets;
    private final ScheduledExecutorService cleanupExecutor;
    private final MetricsService metricsService;
    private SentinelFlowService distributedService;
    private InMemoryRateLimiterBackend localBackend;
    private AdaptiveRateLimitEngine adaptiveEngine;

    @Autowired
    public RateLimiterService(ConfigurationResolver configurationResolver, 
                             RateLimiterConfiguration config, 
                             MetricsService metricsService) {
        this.configurationResolver = configurationResolver;
        this.cleanupIntervalMs = config.getCleanupIntervalMs();
        this.buckets = new ConcurrentHashMap<>();
        this.metricsService = metricsService;
        this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RateLimiter-Cleanup");
            t.setDaemon(true);
            return t;
        });
        
        // Start cleanup task
        startCleanupTask();
    }

    // Constructors for backward compatibility and testing
    public RateLimiterService() {
        this(DefaultConfiguration.RESOLVER, DefaultConfiguration.INSTANCE, null);
    }

    public RateLimiterService(ConfigurationResolver configurationResolver, RateLimiterConfiguration config) {
        this.configurationResolver = configurationResolver;
        this.cleanupIntervalMs = config.getCleanupIntervalMs();
        this.buckets = new ConcurrentHashMap<>();
        this.metricsService = null; // No metrics for testing constructors
        this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RateLimiter-Cleanup");
            t.setDaemon(true);
            return t;
        });
        
        // Start cleanup task
        startCleanupTask();
    }

    public RateLimiterService(int capacity, int refillRate) {
        this(capacity, refillRate, 60000); // Default 60s cleanup interval
    }

    public RateLimiterService(int capacity, int refillRate, long cleanupIntervalMs) {
        RateLimiterConfiguration config = createDefaultConfiguration();
        config.setCapacity(capacity);
        config.setRefillRate(refillRate);
        config.setCleanupIntervalMs(cleanupIntervalMs);
        
        this.configurationResolver = new ConfigurationResolver(config);
        this.cleanupIntervalMs = cleanupIntervalMs;
        this.buckets = new ConcurrentHashMap<>();
        this.metricsService = null; // No metrics for testing constructors
        this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RateLimiter-Cleanup");
            t.setDaemon(true);
            return t;
        });
        
        // Start cleanup task
        startCleanupTask();
    }

    private static RateLimiterConfiguration createDefaultConfiguration() {
        return new RateLimiterConfiguration();
    }

    // Static holder for default configuration to avoid duplicate creation
    private static final class DefaultConfiguration {
        static final RateLimiterConfiguration INSTANCE = createDefaultConfiguration();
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
    public void setAdaptiveEngine(AdaptiveRateLimitEngine adaptiveEngine) {
        this.adaptiveEngine = adaptiveEngine;
    }

    /** The limits enforced for a key right now, including manual overrides and adaptive changes. */
    private RateLimitConfig effectiveConfig(String key) {
        RateLimitConfig config = configurationResolver.resolveConfig(key);
        return adaptiveEngine != null ? adaptiveEngine.applyTo(key, config) : config;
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

        long startTime = System.currentTimeMillis();
        BucketHolder holder = getOrCreateHolder(key, config);
        holder.updateAccessTime();
        LimitResult result = distributedService != null
            ? distributedService.check(key, tokens, config)
            : holder.rateLimiter.check(tokens, true);
        if (config.isTestMode()) {
            result = result.inTestMode();
        }
        long processingTime = System.currentTimeMillis() - startTime;

        if (result.allowed() && !result.wouldBlock()) {
            logger.debug("Rate limit ALLOWED: key={}, tokens_requested={}, remaining_tokens={}, processing_time_ms={}",
                    key, tokens, result.remaining(), processingTime);
        } else {
            logViolation(key, tokens, holder, result, processingTime);
        }

        // Record metrics if available
        if (metricsService != null) {
            if (result.allowed()) {
                metricsService.recordAllowedRequest(key);
            } else {
                metricsService.recordDeniedRequest(key);
            }
            if (result.wouldBlock()) {
                metricsService.recordWouldBlock(key);
            }
            metricsService.recordProcessingTime(key, processingTime);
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

    private BucketHolder getOrCreateHolder(String key, RateLimitConfig config) {
        BucketHolder existing = buckets.get(key);
        if (existing != null && existing.config.equals(config)) {
            return existing;
        }
        return buckets.compute(key, (k, old) -> {
            if (old != null && old.config.equals(config)) {
                return old;
            }
            logger.debug("Created new bucket for key={}, capacity={}, refillRate={}, algorithm={}",
                    k, config.getCapacity(), config.getRefillRate(), config.getAlgorithm());
            if (old == null && metricsService != null) {
                metricsService.recordBucketCreation(k);
            }
            // With Redis the holder only remembers that the key is in use
            return new BucketHolder(distributedService != null ? null
                : InMemoryRateLimiterBackend.createRateLimiter(config, old != null ? old.rateLimiter : null), config);
        });
    }

    private void startCleanupTask() {
        cleanupExecutor.scheduleWithFixedDelay(
            this::cleanupExpiredBuckets,
            cleanupIntervalMs,
            cleanupIntervalMs,
            TimeUnit.MILLISECONDS
        );
    }

    private void cleanupExpiredBuckets() {
        long currentTime = System.currentTimeMillis();
        int initialCount = buckets.size();
        
        buckets.entrySet().removeIf(entry -> {
            BucketHolder holder = entry.getValue();
            // Use the cleanup interval from the bucket's configuration
            long bucketCleanupInterval = holder.config.getCleanupIntervalMs();
            boolean shouldRemove = (currentTime - holder.lastAccessTime) > bucketCleanupInterval;
            
            if (shouldRemove) {
                logger.debug("Cleaning up expired bucket: key={}, last_access={}ms_ago", 
                        entry.getKey(), currentTime - holder.lastAccessTime);
            }
            
            return shouldRemove;
        });
        
        int finalCount = buckets.size();
        int cleanedCount = initialCount - finalCount;
        
        if (cleanedCount > 0) {
            logger.info("Bucket cleanup completed: removed={}, remaining={}", 
                    cleanedCount, finalCount);
            
            // Record cleanup metrics
            if (metricsService != null) {
                metricsService.recordBucketCleanup(cleanedCount);
            }
        }
    }

    // Public method for monitoring bucket count
    public int getBucketCount() {
        return buckets.size();
    }

    /**
     * Clear all buckets and configuration cache. Useful for configuration reloading.
     */
    public void clearBuckets() {
        buckets.clear();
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
        boolean removed = buckets.remove(key) != null;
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
        return new java.util.ArrayList<>(buckets.keySet());
    }

    /**
     * Get statistics for all active keys.
     * @return a map of key to bucket holder for admin purposes
     */
    public java.util.Map<String, BucketHolder> getBucketHolders() {
        return new java.util.HashMap<>(buckets);
    }

    /**
     * Get statistics for a specific active key.
     * @param key the key to get stats for
     * @return bucket holder or null if not found
     */
    public BucketHolder getBucketHolder(String key) {
        return buckets.get(key);
    }

    /**
     * Make BucketHolder accessible for admin operations.
     */
    public static class BucketHolder {
        final RateLimiter rateLimiter;
        final RateLimitConfig config;
        volatile long lastAccessTime;
        final AtomicLong violations = new AtomicLong();
        final AtomicLong nextViolationLog = new AtomicLong();

        public BucketHolder(RateLimiter rateLimiter, RateLimitConfig config) {
            this.rateLimiter = rateLimiter;
            this.config = config;
            this.lastAccessTime = System.currentTimeMillis();
        }

        void updateAccessTime() {
            this.lastAccessTime = System.currentTimeMillis();
        }
        
        public RateLimitConfig getConfig() {
            return config;
        }

        public long getLastAccessTime() {
            return lastAccessTime;
        }
    }

    // Shutdown method for cleanup
    @PreDestroy
    public void shutdown() {
        cleanupExecutor.shutdown();
        try {
            if (!cleanupExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                cleanupExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            cleanupExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}