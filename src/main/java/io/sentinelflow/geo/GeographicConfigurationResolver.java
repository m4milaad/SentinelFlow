package io.sentinelflow.geo;

import io.sentinelflow.models.GeoLocation;
import io.sentinelflow.models.GeographicRateLimitConfig;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.storage.InMemorySharedStore;
import io.sentinelflow.storage.SavedMap;
import io.sentinelflow.storage.SharedStore;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Stream;

/**
 * Resolves geographic rate limit configurations based on location and key patterns.
 * Handles priority-based rule resolution and caching for performance.
 */
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "ratelimiter.geographic.enabled", havingValue = "true", matchIfMissing = false)
public class GeographicConfigurationResolver {
    private static final Logger logger = LoggerFactory.getLogger(GeographicConfigurationResolver.class);

    private final SavedMap<GeographicRateLimitConfig> geographicRules;

    // Cache for resolved configurations
    private static final int MAX_CACHE_SIZE = 10_000;
    // Replaced when rules change, so a request that still read the old ones cannot cache them
    private volatile ConcurrentMap<String, RateLimitConfig> configCache = new ConcurrentHashMap<>();

    @Autowired
    public GeographicConfigurationResolver(SharedStore store, ObjectMapper json) {
        this.geographicRules = new SavedMap<>(store, json, "geographic:rules", GeographicRateLimitConfig.class);
    }

    // For tests
    GeographicConfigurationResolver() {
        this(new InMemorySharedStore(), new ObjectMapper());
    }

    /** Rules added on other instances arrive here. */
    @PostConstruct
    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void reload() {
        if (geographicRules.reload()) {
            clearCache();
        }
    }

    /** The order is the same on every instance, also between rules with the same priority. */
    private Stream<GeographicRateLimitConfig> rules() {
        return geographicRules.values().values().stream()
            .sorted(Comparator.comparingInt(GeographicRateLimitConfig::getPriority).reversed()
                .thenComparing(GeographicRateLimitConfig::getId));
    }

    /**
     * Resolve the appropriate geographic rate limit configuration.
     * Returns null if no geographic rule applies (fallback to standard configuration).
     */
    public RateLimitConfig resolveGeographicConfig(String key, GeoLocation geoLocation) {
        if (geoLocation == null) {
            logger.debug("No geographic location provided, skipping geographic rules");
            return null;
        }

        String cacheKey = createCacheKey(key, geoLocation);
        
        // Check cache first
        ConcurrentMap<String, RateLimitConfig> cache = configCache;
        RateLimitConfig cached = cache.get(cacheKey);
        if (cached != null) {
            logger.debug("Geographic configuration found in cache for key: {} location: {}", key, geoLocation.getCountryCode());
            return cached;
        }

        RateLimitConfig resolved = doResolveGeographicConfig(key, geoLocation);
        
        // Cache the result if found
        if (resolved != null && cache.size() < MAX_CACHE_SIZE && !hasTimeLimitedRules()) {
            cache.put(cacheKey, resolved);
        }
        
        return resolved;
    }

    /** Which rule applies then depends on the clock, so results cannot be cached. */
    private boolean hasTimeLimitedRules() {
        return rules().anyMatch(r -> r.getValidFrom() != null || r.getValidUntil() != null);
    }

    private RateLimitConfig doResolveGeographicConfig(String key, GeoLocation geoLocation) {
        // Find all applicable rules and sort by priority (highest first)
        List<GeographicRateLimitConfig> applicableRules = rules()
                .filter(rule -> rule.appliesTo(geoLocation, key))
                .toList();

        if (applicableRules.isEmpty()) {
            logger.debug("No geographic rules apply for key: {} location: {}", key, geoLocation.getCountryCode());
            return null;
        }

        // Return the highest priority rule
        GeographicRateLimitConfig selectedRule = applicableRules.get(0);
        logger.debug("Selected geographic rule '{}' for key: {} location: {}", 
                    selectedRule.getName(), key, geoLocation.getCountryCode());
        
        return selectedRule.getLimits();
    }

    /**
     * Add a geographic rate limiting rule.
     */
    public void addGeographicRule(GeographicRateLimitConfig rule) {
        if (rule == null) {
            throw new IllegalArgumentException("Geographic rule cannot be null");
        }
        if (rule.getLimits() == null || rule.getLimits().getCapacity() < 1 || rule.getLimits().getRefillRate() < 1) {
            throw new IllegalArgumentException("Geographic rule needs limits with capacity and refill rate of at least 1");
        }
        
        if (rule.getId() == null) {
            rule.setId(java.util.UUID.randomUUID().toString()); // without an id it could not be removed
        }
        geographicRules.put(rule.getId(), rule);
        clearCache(); // Clear cache when rules change
        
        logger.info("Added geographic rule: {}", rule.getName());
    }

    /**
     * Remove a geographic rate limiting rule by ID.
     */
    public boolean removeGeographicRule(String ruleId) {
        boolean removed = geographicRules.remove(ruleId);
        if (removed) {
            clearCache(); // Clear cache when rules change
            logger.info("Removed geographic rule with ID: {}", ruleId);
        }
        return removed;
    }

    /**
     * Get all geographic rules (for administration).
     */
    public List<GeographicRateLimitConfig> getAllGeographicRules() {
        return rules().toList();
    }

    /**
     * Get geographic rules that apply to a specific location.
     */
    public List<GeographicRateLimitConfig> getRulesForLocation(GeoLocation geoLocation) {
        return rules()
                .filter(rule -> appliesLocationOnly(rule, geoLocation))  // Check location only, ignore key patterns
                .toList();
    }
    
    /**
     * Check if a rule applies to a location (ignoring key patterns).
     */
    private boolean appliesLocationOnly(GeographicRateLimitConfig rule, GeoLocation geoLocation) {
        if (!rule.isEnabled()) {
            return false;
        }

        // Check time validity
        LocalDateTime now = LocalDateTime.now();
        if (rule.getValidFrom() != null && now.isBefore(rule.getValidFrom())) {
            return false;
        }
        if (rule.getValidUntil() != null && now.isAfter(rule.getValidUntil())) {
            return false;
        }

        // Check geographic criteria only (ignore key patterns)
        if (geoLocation == null) {
            return false;
        }

        // Check country code match
        if (rule.getCountryCode() != null && !rule.getCountryCode().equalsIgnoreCase(geoLocation.getCountryCode())) {
            return false;
        }

        // Check region match
        if (rule.getRegion() != null && !rule.getRegion().equalsIgnoreCase(geoLocation.getRegion())) {
            return false;
        }

        // Check compliance zone match
        return rule.getComplianceZone() == null || rule.getComplianceZone().equals(geoLocation.getComplianceZone());
    }

    /**
     * Update an existing geographic rule.
     */
    public boolean updateGeographicRule(String ruleId, GeographicRateLimitConfig updatedRule) {
        if (!geographicRules.values().containsKey(ruleId)) {
            return false;
        }
        updatedRule.setId(ruleId); // Ensure ID consistency
        geographicRules.put(ruleId, updatedRule);
        clearCache(); // Clear cache when rules change
        logger.info("Updated geographic rule: {}", ruleId);
        return true;
    }

    /**
     * Clear the configuration cache.
     */
    public void clearCache() {
        configCache = new ConcurrentHashMap<>();
        logger.debug("Geographic configuration cache cleared");
    }

    /**
     * Create a cache key from the rate limiting key and geographic location.
     */
    private String createCacheKey(String key, GeoLocation geoLocation) {
        return String.format("%s:%s:%s:%s", 
                key, 
                geoLocation.getCountryCode(), 
                geoLocation.getRegion(), 
                geoLocation.getComplianceZone());
    }

    /**
     * Get cache statistics for monitoring.
     */
    public java.util.Map<String, Object> getCacheStats() {
        return java.util.Map.of(
            "cacheSize", configCache.size(),
            "rulesCount", geographicRules.values().size()
        );
    }
}
