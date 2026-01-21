package io.sentinelflow.ratelimit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CompositeRateLimiterTest {
    
    private LimitComponent tokenBucketComponent;
    private LimitComponent slidingWindowComponent;
    
    @BeforeEach
    void setUp() {
        tokenBucketComponent = new LimitComponent(
            "token_bucket",
            new TokenBucket(10, 2),
            1.0, 1, "PRIMARY"
        );
        
        slidingWindowComponent = new LimitComponent(
            "sliding_window", 
            new SlidingWindow(5, 1),
            1.0, 2, "SECONDARY"
        );
    }
    
    @Test
    @DisplayName("Should create composite rate limiter with valid components")
    void shouldCreateCompositeRateLimiterWithValidComponents() {
        List<LimitComponent> components = Arrays.asList(tokenBucketComponent, slidingWindowComponent);
        
        CompositeRateLimiter composite = new CompositeRateLimiter(components, CombinationLogic.ALL_MUST_PASS);
        
        assertNotNull(composite);
        assertEquals(CombinationLogic.ALL_MUST_PASS, composite.getCombinationLogic());
        assertEquals(2, composite.getComponents().size());
    }
    
    @Test
    @DisplayName("Should fail to create composite rate limiter with empty components")
    void shouldFailToCreateCompositeRateLimiterWithEmptyComponents() {
        assertThrows(IllegalArgumentException.class, () -> {
            new CompositeRateLimiter(Arrays.asList(), CombinationLogic.ALL_MUST_PASS);
        });
    }
    
    @Test
    @DisplayName("ALL_MUST_PASS: Should allow when all components allow")
    void allMustPass_shouldAllowWhenAllComponentsAllow() {
        List<LimitComponent> components = Arrays.asList(tokenBucketComponent, slidingWindowComponent);
        CompositeRateLimiter composite = new CompositeRateLimiter(components, CombinationLogic.ALL_MUST_PASS);
        
        // Both components should have enough capacity for 1 token
        assertTrue(composite.tryConsume(1));
    }
    
    @Test
    @DisplayName("ALL_MUST_PASS: Should deny when any component denies")
    void allMustPass_shouldDenyWhenAnyComponentDenies() {
        List<LimitComponent> components = Arrays.asList(tokenBucketComponent, slidingWindowComponent);
        CompositeRateLimiter composite = new CompositeRateLimiter(components, CombinationLogic.ALL_MUST_PASS);
        
        // Exhaust the sliding window component (capacity 5)
        for (int i = 0; i < 5; i++) {
            composite.tryConsume(1);
        }
        
        // Next request should be denied because sliding window is exhausted
        assertFalse(composite.tryConsume(1));
    }
    
    @Test
    @DisplayName("ANY_CAN_PASS: Should allow when at least one component allows")
    void anyCanPass_shouldAllowWhenAtLeastOneComponentAllows() {
        List<LimitComponent> components = Arrays.asList(tokenBucketComponent, slidingWindowComponent);
        CompositeRateLimiter composite = new CompositeRateLimiter(components, CombinationLogic.ANY_CAN_PASS);
        
        // Consume tokens to make sliding window deny but token bucket still allow
        for (int i = 0; i < 5; i++) {
            composite.tryConsume(1);
        }
        
        // Should still allow because token bucket has capacity
        assertTrue(composite.tryConsume(1));
    }
    
    @Test
    @DisplayName("WEIGHTED_AVERAGE: Should calculate weighted scores correctly")
    void weightedAverage_shouldCalculateWeightedScoresCorrectly() {
        // Create components with different weights
        LimitComponent heavyWeight = new LimitComponent(
            "heavy", new TokenBucket(10, 2), 3.0, 1
        );
        LimitComponent lightWeight = new LimitComponent(
            "light", new TokenBucket(1, 1), 1.0, 2  // Will be exhausted quickly
        );
        
        List<LimitComponent> components = Arrays.asList(heavyWeight, lightWeight);
        CompositeRateLimiter composite = new CompositeRateLimiter(components, CombinationLogic.WEIGHTED_AVERAGE);
        
        // First request should pass (both components allow)
        assertTrue(composite.tryConsume(1));
        
        // Light component should now be exhausted, but heavy component has high weight
        // Weighted score: (3.0 * 1 + 1.0 * 0) / (3.0 + 1.0) = 0.75 >= 0.5
        assertTrue(composite.tryConsume(1));
    }
    
    @Test
    @DisplayName("Capacity is the largest request that can ever pass under the logic")
    void capacityIsTheLargestRequestThatCanEverPass() {
        // Token bucket: 10, Sliding window: 5
        List<LimitComponent> components = Arrays.asList(tokenBucketComponent, slidingWindowComponent);
        for (CombinationLogic logic : CombinationLogic.values()) {
            CompositeRateLimiter composite = new CompositeRateLimiter(components, logic);
            int expected = logic == CombinationLogic.ANY_CAN_PASS
                || logic == CombinationLogic.WEIGHTED_AVERAGE ? 10 : 5;
            assertEquals(expected, composite.getCapacity(), logic.name());
            assertTrue(composite.check(expected, false).allowed(), logic.name());
            assertFalse(composite.check(expected + 1, false).allowed(), logic.name());
        }
        // Less than half of the weight holds 10, so only what both hold can pass
        CompositeRateLimiter weighted = new CompositeRateLimiter(Arrays.asList(
            new LimitComponent("light", new TokenBucket(10, 2), 1.0, 1),
            new LimitComponent("heavy", new TokenBucket(5, 2), 3.0, 2)), CombinationLogic.WEIGHTED_AVERAGE);
        assertEquals(5, weighted.getCapacity());
    }

    @Test
    void theFullestLimitCountsAsUsed() {
        CompositeRateLimiter composite = new CompositeRateLimiter(
            Arrays.asList(tokenBucketComponent, slidingWindowComponent), CombinationLogic.ALL_MUST_PASS);
        assertTrue(composite.tryConsume(3));
        assertTrue(tokenBucketComponent.getRateLimiter().tryConsume(4));
        assertEquals(7, composite.getUsed());
    }

    @Test
    @DisplayName("PRIORITY_BASED: Should use every component, and none of them when one refuses")
    void priorityBased_shouldNotUseTokensWhenRefused() {
        CompositeRateLimiter composite = new CompositeRateLimiter(
            Arrays.asList(tokenBucketComponent, slidingWindowComponent), CombinationLogic.PRIORITY_BASED);

        assertTrue(composite.tryConsume(5));
        assertEquals(0, slidingWindowComponent.getCurrentTokens());
        int left = tokenBucketComponent.getCurrentTokens();

        assertFalse(composite.tryConsume(1));
        assertTrue(tokenBucketComponent.getCurrentTokens() >= left);
    }
}
