package io.sentinelflow.ratelimit;

import io.sentinelflow.platform.WildcardPatternMatcher;
import io.sentinelflow.schedule.ScheduleService;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Service responsible for resolving rate limit configuration for specific keys.
 * Supports exact key matches, pattern matching, and fallback to default configuration.
 * Also checks for active scheduled overrides.
 */
@Service
public class ConfigurationResolver {
    
    private final RateLimiterConfiguration configuration;
    private ScheduleService schedules;
    
    // Cache for resolved configurations to avoid repeated pattern matching
    private static final int MAX_CACHE_SIZE = 10_000;
    // Replaced when limits change, so a request that still read the old ones cannot cache them
    private volatile ConcurrentMap<String, RateLimitConfig> configCache = new ConcurrentHashMap<>();
    
    @Autowired
    public ConfigurationResolver(RateLimiterConfiguration configuration) {
        this.configuration = configuration;
    }
    
    /**
     * Set the schedules for time-based configuration resolution.
     * This is called after construction to avoid circular dependencies.
     */
    @Autowired(required = false)
    public void setSchedules(ScheduleService schedules) {
        this.schedules = schedules;
    }
    
    /**
     * Resolve the appropriate rate limit configuration for the given key.
     * Order of precedence:
     * 1. Active scheduled overrides (highest priority)
     * 2. Exact key match in per-key overrides
     * 3. Pattern match in pattern configurations (the longest matching pattern wins)
     * 4. Default configuration
     */
    public RateLimitConfig resolveConfig(String key) {
        // 1. Check for active scheduled overrides first
        if (schedules != null) {
            RateLimitConfig scheduledConfig = schedules.limitsFor(key);
            if (scheduledConfig != null) {
                return scheduledConfig;
            }
        }
        
        // 2. Check cache
        ConcurrentMap<String, RateLimitConfig> cache = configCache;
        RateLimitConfig cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        
        RateLimitConfig resolved = doResolveConfig(key);
        
        // Cache the resolved configuration. Keys come from callers, so the cache must not grow without limit.
        if (cache.size() >= MAX_CACHE_SIZE) {
            cache.clear();
        }
        cache.put(key, resolved);
        
        return resolved;
    }
    
    private RateLimitConfig doResolveConfig(String key) {
        RateLimiterConfiguration.Snapshot limits = configuration.snapshot();
        RateLimitConfig exact = limits.keyLimits().get(key);
        if (exact != null) {
            return exact;
        }
        // In order of precedence. '*' is the only wildcard, and no regex is built from the pattern (CWE-400)
        for (RateLimiterConfiguration.PatternLimit candidate : limits.patternLimits()) {
            if (WildcardPatternMatcher.matches(key, candidate.pattern())) {
                return candidate.limit();
            }
        }
        return limits.defaults();
    }
    
    /**
     * Clear the configuration cache. Useful when configuration is updated.
     */
    public void clearCache() {
        configCache = new ConcurrentHashMap<>();
    }
    
    /**
     * Get cache size for testing/monitoring purposes.
     */
    public int getCacheSize() {
        return configCache.size();
    }
}