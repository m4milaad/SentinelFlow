package io.sentinelflow.adaptive;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.sentinelflow.ratelimit.ConfigurationResolver;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.storage.InMemorySharedStore;
import io.sentinelflow.storage.SavedMap;
import io.sentinelflow.storage.SharedStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Main adaptive rate limiting engine that coordinates all components
 */
@Service
public class AdaptiveRateLimitEngine {
    
    private static final Logger logger = LoggerFactory.getLogger(AdaptiveRateLimitEngine.class);
    
    private final TrafficPatternAnalyzer trafficAnalyzer;
    private HealthReports healthReports = new HealthReports(new InMemorySharedStore(), new ObjectMapper());
    private final UserBehaviorModeler behaviorModeler;
    private final AnomalyDetector anomalyDetector;
    private final AdaptiveMLModel adaptiveModel;
    private final ConfigurationResolver configurationResolver;
    
    // Store adaptive configurations and overrides
    private final Map<String, AdaptedLimits> adaptedLimits = new ConcurrentHashMap<>();
    private SavedMap<AdaptationOverride> manualOverrides = savedOverrides(new InMemorySharedStore(), new ObjectMapper());
    private Set<String> lastLevels = Set.of();
    
    // Track active keys that need evaluation
    private final Map<String, Long> trackedKeys = new ConcurrentHashMap<>(); // key -> last request time
    private static final long IDLE_MS = TimeUnit.HOURS.toMillis(1);
    
    // Configuration
    private final boolean enabled;
    private final long evaluationIntervalMs;
    private final double minConfidenceThreshold;
    private final double maxAdjustmentFactor;
    private final int minCapacity;
    private final int maxCapacity;
    
    public AdaptiveRateLimitEngine(
            TrafficPatternAnalyzer trafficAnalyzer,
            UserBehaviorModeler behaviorModeler,
            AnomalyDetector anomalyDetector,
            AdaptiveMLModel adaptiveModel,
            ConfigurationResolver configurationResolver,
            @Value("${ratelimiter.adaptive.enabled:false}") boolean enabled,
            @Value("${ratelimiter.adaptive.evaluation-interval-ms:300000}") long evaluationIntervalMs,
            @Value("${ratelimiter.adaptive.min-confidence-threshold:0.7}") double minConfidenceThreshold,
            @Value("${ratelimiter.adaptive.max-adjustment-factor:2.0}") double maxAdjustmentFactor,
            @Value("${ratelimiter.adaptive.min-capacity:10}") int minCapacity,
            @Value("${ratelimiter.adaptive.max-capacity:100000}") int maxCapacity) {
        
        this.trafficAnalyzer = trafficAnalyzer;
        this.behaviorModeler = behaviorModeler;
        this.anomalyDetector = anomalyDetector;
        this.adaptiveModel = adaptiveModel;
        this.configurationResolver = configurationResolver;
        this.enabled = enabled;
        this.evaluationIntervalMs = evaluationIntervalMs;
        this.minConfidenceThreshold = minConfidenceThreshold;
        this.maxAdjustmentFactor = maxAdjustmentFactor;
        this.minCapacity = minCapacity;
        this.maxCapacity = maxCapacity;
        
        logger.info("Adaptive Rate Limit Engine initialized - enabled: {}, interval: {}ms", 
                   enabled, evaluationIntervalMs);
    }
    
    /** Overrides survive a restart, and together with the health reports they reach every instance. */
    @Autowired(required = false)
    public void setStore(SharedStore store, ObjectMapper json) {
        manualOverrides = savedOverrides(store, json);
        manualOverrides.reload();
        healthReports = new HealthReports(store, json);
    }

    public void reportHealth(HealthReport report) {
        healthReports.add(report);
    }

    /** What services reported in the last minute, newest first. */
    public List<HealthReport> currentHealth() {
        return healthReports.current();
    }

    private static SavedMap<AdaptationOverride> savedOverrides(SharedStore store, ObjectMapper json) {
        return new SavedMap<>(store, json, "adaptive:overrides", AdaptationOverride.class);
    }

    /**
     * Fetches what other instances were told. A service that becomes overloaded or recovers is acted on at once,
     * not only at the next regular evaluation.
     */
    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void followReports() {
        manualOverrides.reload();
        if (!enabled) {
            return;
        }
        healthReports.reload();
        List<HealthReport> current = healthReports.current();
        Set<String> levels = current.stream().map(HealthReport::keys).distinct().map(keys -> {
            SystemHealth health = healthReports.healthFor(keys, current);
            return keys + " " + health.isStressed() + " " + health.hasRoom();
        }).collect(Collectors.toSet());
        if (!levels.equals(lastLevels)) {
            lastLevels = levels;
            evaluateAdaptations();
        }
    }

    /**
     * Evaluate adaptations periodically (every 5 minutes by default)
     */
    @Scheduled(fixedRateString = "${ratelimiter.adaptive.evaluation-interval-ms:300000}")
    public void evaluateAdaptations() {
        if (!enabled) {
            return;
        }
        
        logger.debug("Starting adaptive evaluation cycle");
        forgetIdleKeys();
        
        Set<String> activeKeys = getActiveKeys();
        List<HealthReport> reports = healthReports.current();
        
        int adaptedCount = 0;
        for (String key : activeKeys) {
            try {
                AdaptationDecision decision = generateAdaptationDecision(key, reports);
                
                if (decision.shouldAdapt() && decision.getConfidence() >= minConfidenceThreshold) {
                    applyAdaptation(key, decision);
                    adaptedCount++;
                } else {
                    adaptedLimits.remove(key); // back to the configured limits
                }
            } catch (Exception e) {
                logger.error("Error evaluating adaptation for key: {}", key, e);
            }
        }
        
        if (adaptedCount > 0) {
            logger.info("Adaptive evaluation completed - adapted {} keys", adaptedCount);
        }
    }
    
    private void forgetIdleKeys() {
        long cutoff = System.currentTimeMillis() - IDLE_MS;
        trackedKeys.forEach((key, lastRequest) -> {
            if (lastRequest < cutoff && trackedKeys.remove(key, lastRequest)) {
                adaptedLimits.remove(key);
                trafficAnalyzer.forget(key);
                behaviorModeler.forget(key);
            }
        });
    }

    /**
     * The limits to enforce for a key: manual override, else adapted limits, else {@code config} unchanged.
     */
    public RateLimitConfig applyTo(String key, RateLimitConfig config) {
        AdaptationOverride override = manualOverrides.values().get(key);
        if (override != null) {
            return config.withLimits(override.capacity, override.refillRate);
        }
        AdaptedLimits adapted = adaptedLimits.get(key);
        // Ignore an adaptation that was made for limits that have been reconfigured since
        if (adapted != null && adapted.originalCapacity == config.getCapacity()
                && adapted.originalRefillRate == config.getRefillRate()) {
            return config.withLimits(adapted.adaptedCapacity, adapted.adaptedRefillRate);
        }
        return config;
    }

    /**
     * Generate adaptation decision for a key
     */
    private AdaptationDecision generateAdaptationDecision(String key, List<HealthReport> reports) {
        // Check for manual override
        if (manualOverrides.values().containsKey(key)) {
            logger.debug("Manual override active for key: {}", key);
            return AdaptationDecision.builder()
                .shouldAdapt(false)
                .confidence(1.0)
                .reasoning(Map.of("decision", "Manual override active"))
                .build();
        }
        
        // Get current configuration
        RateLimitConfig currentConfig = configurationResolver.resolveConfig(key);
        
        // Collect signals from all components
        TrafficPattern pattern = trafficAnalyzer.analyzePattern(key);
        SystemHealth health = healthReports.healthFor(key, reports);
        UserBehavior behavior = behaviorModeler.getCurrentBehavior(key);
        AnomalyScore anomaly = anomalyDetector.detectAnomalies(key);
        
        // Rule-based decision
        return adaptiveModel.predict(pattern, health, behavior, anomaly, 
                                     currentConfig.getCapacity(), 
                                     currentConfig.getRefillRate());
    }
    
    /**
     * Apply adaptation decision
     */
    private void applyAdaptation(String key, AdaptationDecision decision) {
        // Get original configuration
        RateLimitConfig originalConfig = configurationResolver.resolveConfig(key);
        
        // Apply safety constraints
        int newCapacity = enforceConstraints(decision.getRecommendedCapacity(), 
                                            originalConfig.getCapacity(), minCapacity);
        int newRefillRate = enforceConstraints(decision.getRecommendedRefillRate(), 
                                              originalConfig.getRefillRate(), 1);
        
        // Store adapted limits
        AdaptedLimits adapted = new AdaptedLimits(
            originalConfig.getCapacity(),
            originalConfig.getRefillRate(),
            newCapacity,
            newRefillRate,
            Instant.now(),
            decision.getReasoning(),
            decision.getConfidence()
        );
        
        adaptedLimits.put(key, adapted);
        
        logger.info("Applied adaptation for key {}: capacity {} -> {}, refillRate {} -> {}, confidence: {}", 
                   key, 
                   originalConfig.getCapacity(), newCapacity,
                   originalConfig.getRefillRate(), newRefillRate,
                   decision.getConfidence());
    }
    
    /**
     * Keep a recommendation within maxAdjustmentFactor of the original and within the absolute bounds.
     * The bounds never move a limit past its original value, so "reduce" can never end up raising it.
     */
    private int enforceConstraints(int recommendedValue, int originalValue, int floor) {
        int lowest = Math.max(Math.min(floor, originalValue), (int) (originalValue / maxAdjustmentFactor));
        int highest = Math.max(originalValue, (int) Math.min(maxCapacity, originalValue * maxAdjustmentFactor));
        return Math.max(lowest, Math.min(highest, recommendedValue));
    }

    /**
     * Get active keys for evaluation
     * Returns all keys that have been tracked during traffic recording
     */
    private Set<String> getActiveKeys() {
        Set<String> keys = new java.util.HashSet<>();
        // Include keys that have traffic recorded
        keys.addAll(trackedKeys.keySet());
        // Include keys with adapted limits
        keys.addAll(adaptedLimits.keySet());
        // Include keys with manual overrides
        keys.addAll(manualOverrides.values().keySet());
        return keys;
    }
    
    /**
     * Get adaptive status for a key
     */
    public AdaptiveStatusInfo getStatus(String key) {
        AdaptationOverride override = manualOverrides.values().get(key);
        if (override != null) {
            RateLimitConfig config = configurationResolver.resolveConfig(key);
            return new AdaptiveStatusInfo("OVERRIDE", 1.0, config.getCapacity(), config.getRefillRate(),
                override.capacity, override.refillRate, Map.of("decision", "Manual override: " + override.reason));
        }

        AdaptedLimits adapted = adaptedLimits.get(key);
        
        if (adapted == null) {
            RateLimitConfig config = configurationResolver.resolveConfig(key);
            return new AdaptiveStatusInfo(
                "STATIC",
                0.0,
                config.getCapacity(),
                config.getRefillRate(),
                config.getCapacity(),
                config.getRefillRate(),
                new HashMap<>()
            );
        }
        
        return new AdaptiveStatusInfo(
            "ADAPTIVE",
            adapted.confidence,
            adapted.originalCapacity,
            adapted.originalRefillRate,
            adapted.adaptedCapacity,
            adapted.adaptedRefillRate,
            adapted.reasoning
        );
    }
    
    /**
     * Set manual override for a key
     */
    public void setOverride(String key, AdaptationOverride override) {
        manualOverrides.put(key, override);
        logger.info("Manual override set for key {}: capacity={}, refillRate={}", 
                   key, override.capacity, override.refillRate);
    }
    
    /** Also those of keys without traffic, which no other list shows. */
    public Set<String> getOverriddenKeys() {
        return new TreeSet<>(manualOverrides.values().keySet());
    }

    /**
     * Remove manual override for a key
     */
    public void removeOverride(String key) {
        manualOverrides.remove(key);
        logger.info("Manual override removed for key: {}", key);
    }
    
    /**
     * Get adapted limits for a key (if any)
     */
    public AdaptedLimits getAdaptedLimits(String key) {
        return adaptedLimits.get(key);
    }
    
    /**
     * Record traffic event for analysis
     */
    public void recordTrafficEvent(String key, int tokensRequested, boolean allowed) {
        if (!enabled) {
            return;
        }
        
        // Track this key for evaluation
        trackedKeys.put(key, System.currentTimeMillis());
        
        trafficAnalyzer.recordTrafficEvent(key, tokensRequested, allowed);
        behaviorModeler.recordRequest(key, tokensRequested, allowed);
    }
    
    /**
     * Adaptive status information
     */
    public static class AdaptiveStatusInfo {
        public final String mode;
        public final double confidence;
        public final int originalCapacity;
        public final int originalRefillRate;
        public final int currentCapacity;
        public final int currentRefillRate;
        public final Map<String, String> reasoning;
        
        public AdaptiveStatusInfo(String mode, double confidence, 
                                 int originalCapacity, int originalRefillRate,
                                 int currentCapacity, int currentRefillRate,
                                 Map<String, String> reasoning) {
            this.mode = mode;
            this.confidence = confidence;
            this.originalCapacity = originalCapacity;
            this.originalRefillRate = originalRefillRate;
            this.currentCapacity = currentCapacity;
            this.currentRefillRate = currentRefillRate;
            this.reasoning = reasoning;
        }
    }
    
    /**
     * Adapted limits holder
     */
    public static class AdaptedLimits {
        public final int originalCapacity;
        public final int originalRefillRate;
        public final int adaptedCapacity;
        public final int adaptedRefillRate;
        public final Instant timestamp;
        public final Map<String, String> reasoning;
        public final double confidence;
        
        public AdaptedLimits(int originalCapacity, int originalRefillRate,
                           int adaptedCapacity, int adaptedRefillRate,
                           Instant timestamp, Map<String, String> reasoning,
                           double confidence) {
            this.originalCapacity = originalCapacity;
            this.originalRefillRate = originalRefillRate;
            this.adaptedCapacity = adaptedCapacity;
            this.adaptedRefillRate = adaptedRefillRate;
            this.timestamp = timestamp;
            this.reasoning = reasoning;
            this.confidence = confidence;
        }
    }
    
    /**
     * Manual override configuration
     */
    public static class AdaptationOverride {
        public final int capacity;
        public final int refillRate;
        public final String reason;
        
        @JsonCreator
        public AdaptationOverride(@JsonProperty("capacity") int capacity, @JsonProperty("refillRate") int refillRate,
                                  @JsonProperty("reason") String reason) {
            this.capacity = capacity;
            this.refillRate = refillRate;
            this.reason = reason;
        }
    }
}
