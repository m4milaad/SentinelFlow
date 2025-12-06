package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.CompositeRateLimitConfig.LimitDefinition;

import java.util.ArrayList;
import java.util.List;

/**
 * Strategy interface for rate limiter backends.
 * Allows pluggable storage backends (Redis, in-memory, etc.)
 */
public interface RateLimiterBackend {
    
    /**
     * Get or create a rate limiter for the given key and configuration.
     * 
     * @param key The rate limit key
     * @param config Rate limit configuration
     * @return RateLimiter instance
     */
    RateLimiter getRateLimiter(String key, RateLimitConfig config);

    /**
     * Check several limits in one step. They are charged together, or not at all when the request is refused.
     */
    GroupResult check(String key, int tokens, List<LimitDefinition> limits, CombinationLogic logic);
    
    /**
     * Check if this backend is available/healthy.
     * 
     * @return true if backend is available, false otherwise
     */
    boolean isAvailable();
    
    /**
     * Forget the state of one key, including the parts of its composite limits.
     *
     * @return whether there was any
     */
    boolean remove(String key);

    /**
     * Where the parts of a key's composite limits are stored. The length keeps "a" and "a:b" apart, and the
     * braces make a Redis Cluster keep the parts on one node, which it needs to check them together.
     */
    static List<String> componentPrefixes(String key) {
        return List.of(componentPrefix(key, false), componentPrefix(key, true));
    }

    private static String componentPrefix(String key, boolean shared) {
        String name = key.length() + ":" + key;
        return shared ? "composite:{shared}:" + name + ":" : "composite:{" + name + "}:";
    }

    /**
     * Where to store each limit. Limits with a key of their own are met by requests of many keys, so such a
     * group is stored in the one shared place.
     */
    static List<String> componentKeys(String key, List<LimitDefinition> limits) {
        boolean shared = false;
        for (LimitDefinition limit : limits) {
            shared |= limit.getKey() != null;
        }
        List<String> keys = new ArrayList<>(limits.size());
        for (LimitDefinition limit : limits) {
            keys.add(componentPrefix(limit.getKey() != null ? limit.getKey() : key, shared) + limit.getName());
        }
        return keys;
    }

    /**
     * Clear all rate limiters (for testing/management).
     */
    void clear();
    
    /**
     * Get the number of active rate limiters.
     * 
     * @return Number of active rate limiters
     */
    int getActiveCount();
}