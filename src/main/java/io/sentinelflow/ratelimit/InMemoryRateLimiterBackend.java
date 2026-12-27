package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.CompositeRateLimitConfig.LimitDefinition;
import jakarta.annotation.PreDestroy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory rate limiter backend.
 * Uses local JVM memory for rate limiter state.
 * This is the fallback when Redis is not available.
 */
@Component
public class InMemoryRateLimiterBackend implements RateLimiterBackend {
    
    private final Object groupLock = new Object();
    private final ConcurrentMap<String, BucketHolder> buckets;
    private final ScheduledExecutorService cleanupExecutor;
    private final long defaultCleanupIntervalMs;
    private final AtomicLong cleanupCounter = new AtomicLong(0);
    private final AtomicLong lastCleanupTime = new AtomicLong(System.currentTimeMillis());
    
    private static class BucketHolder {
        final RateLimiter rateLimiter;
        final RateLimitConfig config;
        volatile long lastAccessTime;

        BucketHolder(RateLimiter rateLimiter, RateLimitConfig config) {
            this.rateLimiter = rateLimiter;
            this.config = config;
            this.lastAccessTime = System.currentTimeMillis();
        }

        void updateAccessTime() {
            this.lastAccessTime = System.currentTimeMillis();
        }
    }
    
    public InMemoryRateLimiterBackend() {
        this(60000); // Default 60 seconds cleanup
    }
    
    public InMemoryRateLimiterBackend(long cleanupIntervalMs) {
        this.buckets = new ConcurrentHashMap<>();
        this.defaultCleanupIntervalMs = cleanupIntervalMs;
        this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "InMemoryRateLimiter-Cleanup");
            t.setDaemon(true);
            // Lower priority for cleanup tasks
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        
        // Start cleanup task
        startCleanupTask();
    }
    
    @Override
    public RateLimiter getRateLimiter(String key, RateLimitConfig config) {
        BucketHolder holder = buckets.get(key);
        if (holder == null || !holder.config.equals(config)) {
            holder = buckets.compute(key, (k, old) -> old != null && old.config.equals(config)
                ? old
                : new BucketHolder(createRateLimiter(config, old != null ? old.rateLimiter : null), config));
        }

        holder.updateAccessTime();
        return holder.rateLimiter;
    }
    
    @Override
    public GroupResult check(String key, int tokens, List<LimitDefinition> limits, CombinationLogic logic) {
        List<String> names = RateLimiterBackend.componentKeys(key, limits);
        List<LimitComponent> components = new ArrayList<>();
        for (int i = 0; i < limits.size(); i++) {
            LimitDefinition limit = limits.get(i);
            components.add(new LimitComponent(limit.getName(), getRateLimiter(names.get(i),
                new RateLimitConfig(limit.getCapacity(), limit.getRefillRate(), 60_000, limit.getAlgorithm())),
                limit.getWeight(), limit.getPriority(), limit.getScope()));
        }
        // Groups can share a limit, so they take turns
        synchronized (groupLock) {
            return new CompositeRateLimiter(components, logic).checkAll(tokens, true);
        }
    }

    @Override
    public boolean isAvailable() {
        return true; // In-memory is always available
    }
    
    @Override
    public boolean remove(String key) {
        List<String> components = RateLimiterBackend.componentPrefixes(key);
        return buckets.keySet().removeIf(name -> name.equals(key) || components.stream().anyMatch(name::startsWith));
    }

    @Override
    public void clear() {
        buckets.clear();
    }
    
    @Override
    public int getActiveCount() {
        return buckets.size();
    }
    
    /**
     * Get cleanup statistics for monitoring.
     */
    public long getCleanupCount() {
        return cleanupCounter.get();
    }
    
    /**
     * Get the last cleanup time.
     */
    public long getLastCleanupTime() {
        return lastCleanupTime.get();
    }
    
    /**
     * Create a limiter to replace {@code previous} after a config change. What was already used
     * stays used, so changing a limit does not hand out a full new quota.
     */
    static RateLimiter createRateLimiter(RateLimitConfig config, RateLimiter previous) {
        RateLimiter limiter = createRateLimiter(config);
        if (previous != null) {
            // A composite reports the sum of its capacities, so look at its fullest component instead
            int used = previous instanceof CompositeRateLimiter composite
                ? composite.getComponents().stream()
                    .mapToInt(c -> c.getRateLimiter().getCapacity() - c.getCurrentTokens()).max().orElse(0)
                : previous.getCapacity() - previous.getCurrentTokens();
            limiter.tryConsume(Math.min(used, limiter.getCurrentTokens()));
        }
        return limiter;
    }

    /**
     * Factory method to create the appropriate rate limiter based on configuration.
     */
    static RateLimiter createRateLimiter(RateLimitConfig config) {
        switch (config.getAlgorithm()) {
            case TOKEN_BUCKET:
                return new TokenBucket(config.getCapacity(), config.getRefillRate());
            case SLIDING_WINDOW:
                return new SlidingWindow(config.getCapacity(), config.getRefillRate());
            case FIXED_WINDOW:
                return new FixedWindow(config.getCapacity(), config.getRefillRate());
            case LEAKY_BUCKET:
                // Capacity is the bucket size and refillRate the leak rate
                return new LeakyBucket(config.getCapacity(), config.getRefillRate());
            case COMPOSITE:
                return CompositeRateLimiter.standard(config.getCapacity(),
                    new TokenBucket(config.getCapacity(), config.getRefillRate()),
                    windowCapacity -> new SlidingWindow(windowCapacity, config.getRefillRate()));
            default:
                throw new IllegalArgumentException("Unknown algorithm: " + config.getAlgorithm());
        }
    }
    
    private void startCleanupTask() {
        ConcurrentMap<String, BucketHolder> bucketsToClean = buckets;
        AtomicLong cleanupCounterToUpdate = cleanupCounter;
        AtomicLong lastCleanupTimeToUpdate = lastCleanupTime;
        cleanupExecutor.scheduleWithFixedDelay(
            () -> cleanupExpiredBuckets(
                bucketsToClean,
                cleanupCounterToUpdate,
                lastCleanupTimeToUpdate
            ),
            defaultCleanupIntervalMs,
            defaultCleanupIntervalMs,
            TimeUnit.MILLISECONDS
        );
    }

    /**
     * Async cleanup method that can be executed in background.
     */
    @Async("rateLimiterTaskExecutor")
    protected void cleanupExpiredBucketsAsync() {
        cleanupExpiredBuckets(buckets, cleanupCounter, lastCleanupTime);
    }

    private static void cleanupExpiredBuckets(
        ConcurrentMap<String, BucketHolder> buckets,
        AtomicLong cleanupCounter,
        AtomicLong lastCleanupTime
    ) {
        long currentTime = System.currentTimeMillis();
        int sizeBefore = buckets.size();
        
        buckets.entrySet().removeIf(entry -> {
            BucketHolder holder = entry.getValue();
            // Use the cleanup interval from the bucket's configuration
            long bucketCleanupInterval = holder.config.getCleanupIntervalMs();
            return (currentTime - holder.lastAccessTime) > bucketCleanupInterval;
        });
        
        int sizeAfter = buckets.size();
        if (sizeBefore != sizeAfter) {
            cleanupCounter.incrementAndGet();
            lastCleanupTime.set(currentTime);
        }
    }
    
    /**
     * Force immediate cleanup for testing or manual triggers.
     */
    public void forceCleanup() {
        cleanupExpiredBuckets(buckets, cleanupCounter, lastCleanupTime);
    }
    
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
