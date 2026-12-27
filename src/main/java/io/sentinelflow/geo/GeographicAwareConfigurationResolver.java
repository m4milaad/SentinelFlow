package io.sentinelflow.geo;

import io.sentinelflow.models.GeoLocation;
import io.sentinelflow.ratelimit.ConfigurationResolver;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.ratelimit.RateLimiterConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * Geographic-aware configuration resolver that extends the standard ConfigurationResolver.
 * Handles geographic rate limit configurations with fallback to standard configurations.
 */
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "ratelimiter.geographic.enabled", havingValue = "true", matchIfMissing = false)
public class GeographicAwareConfigurationResolver extends ConfigurationResolver {
    private static final Logger logger = LoggerFactory.getLogger(GeographicAwareConfigurationResolver.class);

    private final GeographicConfigurationResolver geographicConfigResolver;
    
    // Thread-local storage for geographic context during rate limiting
    private static final ThreadLocal<GeoLocation> GEOGRAPHIC_CONTEXT = new ThreadLocal<>();
    
    @Autowired
    public GeographicAwareConfigurationResolver(RateLimiterConfiguration configuration,
                                              GeographicConfigurationResolver geographicConfigResolver) {
        super(configuration);
        this.geographicConfigResolver = geographicConfigResolver;
    }

    /**
     * Set the geographic context for the current thread.
     * This should be called before resolving configuration for geographic rate limiting.
     */
    public static void setGeographicContext(GeoLocation geoLocation) {
        GEOGRAPHIC_CONTEXT.set(geoLocation);
    }

    /**
     * Clear the geographic context for the current thread.
     */
    public static void clearGeographicContext() {
        GEOGRAPHIC_CONTEXT.remove();
    }

    /**
     * Get the current geographic context.
     */
    public static GeoLocation getGeographicContext() {
        return GEOGRAPHIC_CONTEXT.get();
    }

    /**
     * Resolve configuration with geographic awareness.
     * If geographic context is set, try to resolve geographic configuration first.
     */
    @Override
    public RateLimitConfig resolveConfig(String key) {
        GeoLocation geoLocation = GEOGRAPHIC_CONTEXT.get();
        
        if (geoLocation != null) {
            // Try geographic configuration first
            RateLimitConfig geographicConfig = geographicConfigResolver.resolveGeographicConfig(key, geoLocation);
            if (geographicConfig != null) {
                logger.debug("Using geographic configuration for key: {} location: {} rule: {}", 
                           key, geoLocation.getCountryCode(), geographicConfig);
                return geographicConfig;
            }
        }
        
        // Fallback to standard configuration
        logger.debug("Using standard configuration for key: {}", key);
        return super.resolveConfig(key);
    }

    /**
     * Resolve configuration with explicit geographic context.
     */
    public RateLimitConfig resolveConfig(String key, GeoLocation geoLocation) {
        if (geoLocation == null) {
            return super.resolveConfig(key);
        }
        
        RateLimitConfig geographicConfig = geographicConfigResolver.resolveGeographicConfig(key, geoLocation);
        if (geographicConfig != null) {
            return geographicConfig;
        }
        
        return super.resolveConfig(key);
    }

    /**
     * Clear all caches (both standard and geographic).
     */
    @Override
    public void clearCache() {
        super.clearCache();
        geographicConfigResolver.clearCache();
        logger.debug("Geographic configuration cache cleared");
    }

    /**
     * Get cache statistics including geographic cache.
     */
    public java.util.Map<String, Object> getExtendedCacheStats() {
        return java.util.Map.of(
            "standardCacheSize", getCacheSize(),
            "geographicCacheSize", geographicConfigResolver.getCacheStats().getOrDefault("cacheSize", 0)
        );
    }
}