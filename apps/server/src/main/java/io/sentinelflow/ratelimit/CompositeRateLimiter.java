package io.sentinelflow.ratelimit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Composite rate limiter that combines multiple rate limiting algorithms
 * with configurable combination logic.
 */
public final class CompositeRateLimiter implements RateLimiter {
    
    private final List<LimitComponent> components;
    private final CombinationLogic combinationLogic;
    private final Object lock = new Object();
    
    public CompositeRateLimiter(List<LimitComponent> components, CombinationLogic combinationLogic) {
        if (components == null || components.isEmpty()) {
            throw new IllegalArgumentException("Composite rate limiter must have at least one component");
        }
        
        this.components = List.copyOf(components);
        this.combinationLogic = combinationLogic;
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
            int count = components.size();
            LimitResult[] before = new LimitResult[count];
            double totalWeight = 0;
            double passingWeight = 0;
            int passing = 0;
            for (int i = 0; i < count; i++) {
                before[i] = components.get(i).getRateLimiter().check(tokens, false);
                double weight = components.get(i).getWeight();
                totalWeight += weight;
                if (before[i].allowed()) {
                    passing++;
                    passingWeight += weight;
                }
            }
            boolean allowed = combinationLogic.isEnough(passing, count, passingWeight, totalWeight);

            boolean charging = allowed && charge;
            List<GroupResult.Part> parts = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                LimitResult result = before[i];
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

    /** The largest request that can ever pass: as much as enough of the limits hold. */
    @Override
    public int getCapacity() {
        int[] capacities = components.stream().mapToInt(c -> c.getRateLimiter().getCapacity()).toArray();
        Arrays.sort(capacities);
        double total = components.stream().mapToDouble(LimitComponent::getWeight).sum();
        for (int i = capacities.length - 1; i >= 0; i--) {
            int size = capacities[i];
            int passing = 0;
            double weight = 0;
            for (LimitComponent component : components) {
                if (component.getRateLimiter().getCapacity() >= size) {
                    passing++;
                    weight += component.getWeight();
                }
            }
            if (combinationLogic.isEnough(passing, capacities.length, weight, total)) {
                return size;
            }
        }
        return 0;
    }

    /** The fullest of the limits counts. */
    @Override
    public int getUsed() {
        return components.stream().mapToInt(component -> component.getRateLimiter().getUsed()).max().orElse(0);
    }

    @Override
    public boolean isUnused() {
        return components.stream().allMatch(component -> component.getRateLimiter().isUnused());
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
    
}