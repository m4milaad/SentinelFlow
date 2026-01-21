package io.sentinelflow.ratelimit;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Configuration for composite rate limiting with multiple algorithm support.
 */
public class CompositeRateLimitConfig {
    
    private final List<LimitDefinition> limits;
    private final CombinationLogic combinationLogic;
    private final Map<String, Double> weights;
    private final boolean hierarchical;
    
    public CompositeRateLimitConfig(List<LimitDefinition> limits, CombinationLogic combinationLogic) {
        this(limits, combinationLogic, null, false);
    }
    
    @JsonCreator
    public CompositeRateLimitConfig(@JsonProperty("limits") List<LimitDefinition> limits, 
                                  @JsonProperty("combinationLogic") CombinationLogic combinationLogic,
                                  @JsonProperty("weights") Map<String, Double> weights,
                                  @JsonProperty("hierarchical") boolean hierarchical) {
        // Not List.copyOf: a null element has to reach validation
        this.limits = limits == null ? null : Collections.unmodifiableList(new ArrayList<>(limits));
        this.combinationLogic = combinationLogic != null ? combinationLogic : CombinationLogic.ALL_MUST_PASS;
        this.weights = weights == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(weights));
        this.hierarchical = hierarchical;
    }
    
    /**
     * Definition of a single limit component within a composite configuration.
     */
    public static class LimitDefinition {
        private final String name;
        private final RateLimitAlgorithm algorithm;
        private final String scope; // USER, TENANT, GLOBAL
        private final int capacity;
        private final int refillRate;
        private final double weight;
        private final int priority;
        private final String keyPattern; // For hierarchical limiting
        private final String key;
        private final Integer windowSeconds;
        
        public LimitDefinition(String name, RateLimitAlgorithm algorithm, int capacity, int refillRate) {
            this(name, algorithm, null, capacity, refillRate, 1.0, 0, null);
        }
        
        public LimitDefinition(String name, RateLimitAlgorithm algorithm, String scope, int capacity, int refillRate,
                               double weight, int priority, String keyPattern) {
            this(name, algorithm, scope, capacity, refillRate, weight, priority, keyPattern, null, null);
        }

        public LimitDefinition(String name, RateLimitAlgorithm algorithm, String scope, int capacity, int refillRate,
                               double weight, int priority, String keyPattern, String key) {
            this(name, algorithm, scope, capacity, refillRate, weight, priority, keyPattern, key, null);
        }

        @JsonCreator
        public LimitDefinition(@JsonProperty("name") String name, 
                              @JsonProperty("algorithm") RateLimitAlgorithm algorithm, 
                              @JsonProperty("scope") String scope, 
                              @JsonProperty("capacity") int capacity, 
                              @JsonProperty("refillRate") int refillRate, 
                              @JsonProperty("weight") double weight, 
                              @JsonProperty("priority") int priority, 
                              @JsonProperty("keyPattern") String keyPattern,
                              @JsonProperty("key") String key,
                              @JsonProperty("windowSeconds") Integer windowSeconds) {
            this.name = name;
            this.algorithm = algorithm != null ? algorithm : RateLimitAlgorithm.TOKEN_BUCKET;
            this.scope = scope;
            this.capacity = capacity;
            this.refillRate = refillRate;
            this.weight = weight > 0 ? weight : 1.0;
            this.priority = priority;
            this.keyPattern = keyPattern;
            this.key = key == null || key.isBlank() ? null : key;
            this.windowSeconds = windowSeconds;
        }

        RateLimitConfig toConfig() {
            return new RateLimitConfig(capacity, refillRate, 60_000, algorithm, false, windowSeconds);
        }
        
        // Getters
        public String getName() { return name; }
        public RateLimitAlgorithm getAlgorithm() { return algorithm; }
        public String getScope() { return scope; }
        public int getCapacity() { return capacity; }
        public int getRefillRate() { return refillRate; }
        public double getWeight() { return weight; }
        public int getPriority() { return priority; }
        public String getKeyPattern() { return keyPattern; }
        /** What this limit counts, such as "org:acme". Requests that name the same key share it. Null = the request's key. */
        public String getKey() { return key; }
        /** For the algorithms with windows. Null for their usual length. */
        public Integer getWindowSeconds() { return windowSeconds; }
        
        @Override
        public String toString() {
            return "LimitDefinition{" +
                    "name='" + name + '\'' +
                    ", algorithm=" + algorithm +
                    ", scope='" + scope + '\'' +
                    ", capacity=" + capacity +
                    ", refillRate=" + refillRate +
                    ", weight=" + weight +
                    ", priority=" + priority +
                    ", keyPattern='" + keyPattern + '\'' +
                    ", windowSeconds=" + windowSeconds +
                    '}';
        }
    }
    
    /**
     * The limits as they are to be checked: valid, and each with the weight that counts, which is its entry
     * in {@code weights} if that is above 0, else its own.
     *
     * @throws IllegalArgumentException if the limits cannot be checked
     */
    List<LimitDefinition> limitsToCheck() {
        if (limits == null || limits.isEmpty()) {
            throw new IllegalArgumentException("compositeConfig needs at least one limit");
        }
        Set<String> names = new HashSet<>();
        for (LimitDefinition limit : limits) {
            if (limit == null || limit.name == null || limit.name.isBlank() || !names.add(limit.name)) {
                throw new IllegalArgumentException("Every limit in compositeConfig needs its own name");
            }
            if (!limit.toConfig().makesSense()) {
                throw new IllegalArgumentException("Capacity, refill rate and window must be at least 1: " + limit.name);
            }
            if (limit.algorithm == RateLimitAlgorithm.COMPOSITE) {
                throw new IllegalArgumentException("A composite limit cannot contain another composite");
            }
        }
        return limits.stream().map(this::weighted).toList();
    }

    private LimitDefinition weighted(LimitDefinition limit) {
        Double weight = weights == null ? null : weights.get(limit.name);
        return weight != null && weight > 0 ? new LimitDefinition(limit.name, limit.algorithm, limit.scope,
            limit.capacity, limit.refillRate, weight, limit.priority, limit.keyPattern, limit.key, limit.windowSeconds)
            : limit;
    }

    public List<LimitDefinition> getLimits() { return limits; }
    public CombinationLogic getCombinationLogic() { return combinationLogic; }
    public Map<String, Double> getWeights() { return weights; }
    public boolean isHierarchical() { return hierarchical; }
    
    @Override
    public String toString() {
        return "CompositeRateLimitConfig{" +
                "limits=" + limits +
                ", combinationLogic=" + combinationLogic +
                ", weights=" + weights +
                ", hierarchical=" + hierarchical +
                '}';
    }
}