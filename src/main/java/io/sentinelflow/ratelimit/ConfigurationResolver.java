package io.sentinelflow.ratelimit;

import io.sentinelflow.schedule.ScheduleManagerService;
import io.sentinelflow.util.WildcardPatternMatcher;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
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
    private ScheduleManagerService scheduleManager;
    
    // Cache for resolved configurations to avoid repeated pattern matching
    private static final int MAX_CACHE_SIZE = 10_000;
    // Replaced when limits change, so a request that still read the old ones cannot cache them
    private volatile ConcurrentMap<String, RateLimitConfig> configCache = new ConcurrentHashMap<>();
    
    @Autowired
    public ConfigurationResolver(RateLimiterConfiguration configuration) {
        this.configuration = configuration;
    }
    
    /**
     * Set the schedule manager for schedule-based configuration resolution.
     * This is called after construction to avoid circular dependencies.
     */
    @Autowired(required = false)
    public void setScheduleManager(ScheduleManagerService scheduleManager) {
        this.scheduleManager = scheduleManager;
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
        if (scheduleManager != null) {
            RateLimitConfig scheduledConfig = scheduleManager.getActiveConfig(key);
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
        // 1. Check exact key match
        RateLimiterConfiguration.KeyConfig keyConfig = configuration.getKeys().get(key);
        if (keyConfig != null) {
            return createConfig(keyConfig);
        }
        
        // 2. Check pattern matches: the longest pattern is the most specific one
        Optional<Map.Entry<String, RateLimiterConfiguration.KeyConfig>> match =
            configuration.getPatterns().entrySet().stream()
                .filter(entry -> matchesPattern(key, entry.getKey()))
                .max(Comparator.comparingInt((Map.Entry<String, RateLimiterConfiguration.KeyConfig> entry) ->
                    entry.getKey().length()).thenComparing(Map.Entry::getKey));
        if (match.isPresent()) {
            return createConfig(match.get().getValue());
        }
        
        // 3. Return default configuration
        return configuration.getDefaultConfig();
    }
    
    /**
     * Create RateLimitConfig from KeyConfig, using defaults for unspecified values.
     */
    private RateLimitConfig createConfig(RateLimiterConfiguration.KeyConfig keyConfig) {
        int capacity = keyConfig.getCapacity() > 0 ? keyConfig.getCapacity() : configuration.getCapacity();
        int refillRate = keyConfig.getRefillRate() > 0 ? keyConfig.getRefillRate() : configuration.getRefillRate();
        long cleanupInterval = keyConfig.getCleanupIntervalMs() != null && keyConfig.getCleanupIntervalMs() > 0 
            ? keyConfig.getCleanupIntervalMs() 
            : configuration.getCleanupIntervalMs();
        RateLimitAlgorithm algorithm = keyConfig.getAlgorithm() != null 
            ? keyConfig.getAlgorithm() 
            : configuration.getAlgorithm();
            
        return new RateLimitConfig(capacity, refillRate, cleanupInterval, algorithm, keyConfig.isTestMode());
    }
    
    /**
     * Simple pattern matching supporting '*' wildcard.
     * Examples:
     * - "user:*" matches "user:123", "user:abc", etc.
     * - "*:admin" matches "user:admin", "system:admin", etc.
     * - "api:v1:*" matches "api:v1:users", "api:v1:orders", etc.
     * Delegates to a linear-time matcher instead of compiling
     * user-controlled patterns into a regex, which avoids a regular
     * expression / ReDoS injection risk (CWE-400).
     */
    private boolean matchesPattern(String key, String pattern) {
        return WildcardPatternMatcher.matches(key, pattern);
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