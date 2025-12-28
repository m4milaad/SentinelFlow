package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.CompositeRateLimitConfig.LimitDefinition;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * In-memory rate limiter backend.
 * Uses local JVM memory for rate limiter state.
 * This is the fallback when Redis is not available.
 */
@Component
public class InMemoryRateLimiterBackend implements RateLimiterBackend {

    private final Object groupLock = new Object();
    private final LimiterStore<LimiterStore.Entry> store;

    public InMemoryRateLimiterBackend() {
        this(60000); // Default 60 seconds cleanup
    }

    public InMemoryRateLimiterBackend(long cleanupIntervalMs) {
        this(cleanupIntervalMs, System::currentTimeMillis);
    }

    InMemoryRateLimiterBackend(long cleanupIntervalMs, LongSupplier clock) {
        this.store = new LimiterStore<>("InMemoryRateLimiter-Cleanup", cleanupIntervalMs, clock, LimiterStore.MAX_KEYS,
            (key, config, old) -> new LimiterStore.Entry(
                createRateLimiter(config, old != null ? old.rateLimiter : null, clock), config),
            LoggerFactory.getLogger(InMemoryRateLimiterBackend.class));
    }

    @Override
    public RateLimiter getRateLimiter(String key, RateLimitConfig config) {
        return store.get(key, config).rateLimiter;
    }

    @Override
    public GroupResult check(String key, int tokens, List<LimitDefinition> limits, CombinationLogic logic) {
        List<String> names = RateLimiterBackend.componentKeys(key, limits);
        List<LimitComponent> components = new ArrayList<>(limits.size());
        for (int i = 0; i < limits.size(); i++) {
            LimitDefinition limit = limits.get(i);
            components.add(new LimitComponent(limit.getName(), getRateLimiter(names.get(i), limit.toConfig()),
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
        return store.keys().removeIf(name -> name.equals(key) || components.stream().anyMatch(name::startsWith));
    }

    @Override
    public void clear() {
        store.clear();
    }

    @Override
    public int getActiveCount() {
        return store.size();
    }

    /**
     * Create a limiter to replace {@code previous} after a config change. What was already used
     * stays used, so changing a limit does not hand out a full new quota.
     */
    static RateLimiter createRateLimiter(RateLimitConfig config, RateLimiter previous, LongSupplier clock) {
        RateLimiter limiter = newRateLimiter(config, clock);
        if (previous != null) {
            limiter.tryConsume(Math.min(previous.getUsed(), limiter.getCurrentTokens()));
        }
        return limiter;
    }

    /**
     * Factory method to create the appropriate rate limiter based on configuration.
     */
    static RateLimiter createRateLimiter(RateLimitConfig config) {
        return newRateLimiter(config, System::currentTimeMillis);
    }

    private static RateLimiter newRateLimiter(RateLimitConfig config, LongSupplier clock) {
        int capacity = config.getCapacity();
        int refillRate = config.getRefillRate();
        return switch (config.getAlgorithm()) {
            case TOKEN_BUCKET -> new TokenBucket(capacity, refillRate, clock);
            case SLIDING_WINDOW -> new SlidingWindow(capacity, refillRate, config.windowMs(), clock);
            case FIXED_WINDOW -> new FixedWindow(capacity, refillRate, config.windowMs(), clock);
            // Capacity is the bucket size and refillRate the leak rate
            case LEAKY_BUCKET -> new LeakyBucket(capacity, refillRate, clock);
            case COMPOSITE -> CompositeRateLimiter.standard(capacity, new TokenBucket(capacity, refillRate, clock),
                windowCapacity -> new SlidingWindow(windowCapacity, refillRate,
                    RateLimitAlgorithm.SLIDING_WINDOW.windowMs(null), clock));
        };
    }

    /**
     * Force immediate cleanup for testing or manual triggers.
     */
    public void forceCleanup() {
        store.cleanUp();
    }

    @PreDestroy
    public void shutdown() {
        store.close();
    }
}
