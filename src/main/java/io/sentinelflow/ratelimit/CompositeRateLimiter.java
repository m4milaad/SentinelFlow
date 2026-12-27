package io.sentinelflow.ratelimit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

/**
 * Composite rate limiter that combines multiple rate limiting algorithms
 * with configurable combination logic.
 */
public final class CompositeRateLimiter implements RateLimiter {
    
    private final List<LimitComponent> components;
    private final CombinationLogic combinationLogic;
    private final Map<String, Double> componentWeights;
    private final Object lock = new Object();
    
    public CompositeRateLimiter(List<LimitComponent> components, CombinationLogic combinationLogic) {
        if (components == null || components.isEmpty()) {
            throw new IllegalArgumentException("Composite rate limiter must have at least one component");
        }
        
        this.components = new ArrayList<>(components);
        this.combinationLogic = combinationLogic;
        this.componentWeights = components.stream()
                .collect(Collectors.toMap(LimitComponent::getName, LimitComponent::getWeight));
    }
    
    /**
     * The COMPOSITE algorithm without a custom definition: a token bucket plus a one second
     * window of half the capacity, so a full bucket cannot be emptied in a single burst.
     */
    static CompositeRateLimiter standard(int capacity, RateLimiter tokenBucket, IntFunction<RateLimiter> slidingWindow) {
        return new CompositeRateLimiter(List.of(
            new LimitComponent("token_bucket", tokenBucket, 1.0, 1, "PRIMARY"),
            new LimitComponent("sliding_window", slidingWindow.apply(Math.max(1, capacity / 2)), 1.0, 2, "SECONDARY")
        ), CombinationLogic.ALL_MUST_PASS);
    }

    @Override
    public LimitResult check(int tokens, boolean charge) {
        return checkAll(tokens, charge).overall();
    }

    /** Charges the components together, or none of them when the request is refused. */
    GroupResult checkAll(int tokens, boolean charge) {
        synchronized (lock) {
            List<LimitResult> before = components.stream().map(c -> c.getRateLimiter().check(tokens, false)).toList();
            double totalWeight = 0;
            double passingWeight = 0;
            int passing = 0;
            for (int i = 0; i < components.size(); i++) {
                double weight = components.get(i).getWeight();
                totalWeight += weight;
                if (before.get(i).allowed()) {
                    passing++;
                    passingWeight += weight;
                }
            }
            boolean allowed = combinationLogic.isEnough(passing, components.size(), passingWeight, totalWeight);

            boolean charging = allowed && charge;
            List<GroupResult.Part> parts = new ArrayList<>();
            for (int i = 0; i < components.size(); i++) {
                LimitResult result = before.get(i);
                LimitResult after = result;
                if (charging && result.allowed()) {
                    after = components.get(i).getRateLimiter().check(tokens, true);
                    charging = combinationLogic != CombinationLogic.ANY_CAN_PASS; // one is enough
                }
                parts.add(new GroupResult.Part(result.allowed(), result.limit(), result.remaining(), after.remaining(),
                    result.retryAfterMs(), after.resetAfterMs(), components.get(i).getWeight()));
            }
            return GroupResult.of(combinationLogic, allowed, parts);
        }
    }

    @Override
    public int getCurrentTokens() {
        // Return minimum available tokens across all components
        return components.stream()
                .mapToInt(LimitComponent::getCurrentTokens)
                .min()
                .orElse(0);
    }
    
    @Override
    public int getCapacity() {
        // Return sum of all component capacities
        return components.stream()
                .mapToInt(component -> component.getRateLimiter().getCapacity())
                .sum();
    }
    
    @Override
    public int getRefillRate() {
        // Return average refill rate across components
        return (int) components.stream()
                .mapToInt(component -> component.getRateLimiter().getRefillRate())
                .average()
                .orElse(0);
    }
    
    @Override
    public long getLastRefillTime() {
        // Return most recent refill time across components
        return components.stream()
                .mapToLong(component -> component.getRateLimiter().getLastRefillTime())
                .max()
                .orElse(System.currentTimeMillis());
    }
    
    /**
     * Get all components in this composite rate limiter.
     */
    public List<LimitComponent> getComponents() {
        return Collections.unmodifiableList(components);
    }
    
    /**
     * Get the combination logic used by this composite rate limiter.
     */
    public CombinationLogic getCombinationLogic() {
        return combinationLogic;
    }
    
    /**
     * Get component weights map.
     */
    public Map<String, Double> getComponentWeights() {
        return Collections.unmodifiableMap(componentWeights);
    }
}