package io.sentinelflow.ratelimit;

import io.sentinelflow.models.CompositeRateLimitResponse;
import io.sentinelflow.models.CompositeRateLimitResponse.ComponentResult;
import io.sentinelflow.models.CompositeRateLimitResponse.CombinationResult;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Service for handling composite rate limiting operations.
 * Provides detailed results for each component in the composite rate limiter.
 */
@Service
public class CompositeRateLimiterService {
    
    private final RateLimiterService rateLimiterService;
    // Holds the component limiters when Redis is disabled
    private final InMemoryRateLimiterBackend localBackend = new InMemoryRateLimiterBackend();
    private SentinelFlowService distributedService;
    
    public CompositeRateLimiterService(RateLimiterService rateLimiterService) {
        this.rateLimiterService = rateLimiterService;
    }
    
    /**
     * Check composite rate limits with detailed component results.
     */
    public CompositeRateLimitResponse checkCompositeRateLimit(String key, int tokens, CompositeRateLimitConfig config) {
        if (config == null) {
            // Fall back to regular rate limiting if no composite config provided
            boolean allowed = rateLimiterService.isAllowed(key, tokens);
            return createSimpleCompositeResponse(key, tokens, allowed);
        }
        
        List<CompositeRateLimitConfig.LimitDefinition> limits = validateLimits(config.getLimits());
        return distributedService != null
            ? distributedService.withBackend(backend -> check(backend, key, tokens, config, limits))
            : check(localBackend, key, tokens, config, limits);
    }

    @Autowired(required = false)
    public void setDistributedService(SentinelFlowService distributedService) {
        this.distributedService = distributedService;
    }

    @PreDestroy
    void shutdown() {
        localBackend.shutdown();
    }

    private CompositeRateLimitResponse check(RateLimiterBackend backend, String key, int tokens,
                                             CompositeRateLimitConfig config,
                                             List<CompositeRateLimitConfig.LimitDefinition> limits) {
        List<LimitComponent> components = createLimitComponents(backend, key, limits);
        CompositeRateLimiter compositeRateLimiter = new CompositeRateLimiter(components, config.getCombinationLogic());
        
        // Collect component results before attempting consumption
        Map<String, ComponentResult> componentResults = new LinkedHashMap<>();
        for (LimitComponent component : components) {
            int currentTokens = component.getCurrentTokens();
            boolean wouldAllow = currentTokens >= tokens;
            componentResults.put(component.getName(), new ComponentResult(
                wouldAllow, currentTokens, component.getRateLimiter().getCapacity(), component.getScope()
            ));
        }
        
        // Attempt to consume tokens
        boolean allowed = compositeRateLimiter.tryConsume(tokens);
        
        // Determine which component caused the limitation (if any)
        String limitingComponent = null;
        if (!allowed) {
            limitingComponent = findLimitingComponent(componentResults, config.getCombinationLogic());
        }
        
        // Create combination result with scoring
        CombinationResult combinationResult = createCombinationResult(
            config.getCombinationLogic(), componentResults, config.getWeights()
        );
        
        return new CompositeRateLimitResponse(
            key, tokens, allowed, componentResults, limitingComponent, combinationResult
        );
    }
    
    private List<CompositeRateLimitConfig.LimitDefinition> validateLimits(
            List<CompositeRateLimitConfig.LimitDefinition> limits) {
        if (limits == null || limits.isEmpty()) {
            throw new IllegalArgumentException("compositeConfig needs at least one limit");
        }
        Set<String> names = new HashSet<>();
        for (CompositeRateLimitConfig.LimitDefinition limit : limits) {
            if (limit == null || limit.getName() == null || limit.getName().isBlank() || !names.add(limit.getName())) {
                throw new IllegalArgumentException("Every limit in compositeConfig needs its own name");
            }
            if (limit.getCapacity() < 1 || limit.getRefillRate() < 1) {
                throw new IllegalArgumentException("Capacity and refill rate must be at least 1: " + limit.getName());
            }
            if (limit.getAlgorithm() == RateLimitAlgorithm.COMPOSITE) {
                throw new IllegalArgumentException("A composite limit cannot contain another composite");
            }
        }
        return limits;
    }

    /**
     * The backend keeps the state of each component under its own key, so it lasts across requests.
     */
    private List<LimitComponent> createLimitComponents(RateLimiterBackend backend, String baseKey,
                                                       List<CompositeRateLimitConfig.LimitDefinition> limits) {
        List<LimitComponent> components = new ArrayList<>();
        for (CompositeRateLimitConfig.LimitDefinition limit : limits) {
            RateLimiter rateLimiter = backend.getRateLimiter("composite:" + limit.getName() + ":" + baseKey,
                new RateLimitConfig(limit.getCapacity(), limit.getRefillRate(), 60_000, limit.getAlgorithm()));
            components.add(new LimitComponent(
                limit.getName(), rateLimiter, limit.getWeight(), limit.getPriority(), limit.getScope()));
        }
        return components;
    }

    /**
     * Find which component caused the rate limiting.
     */
    private String findLimitingComponent(Map<String, ComponentResult> componentResults, CombinationLogic logic) {
        switch (logic) {
            case ALL_MUST_PASS:
            case HIERARCHICAL_AND:
            case PRIORITY_BASED:
                // Find first component that would not allow
                return componentResults.entrySet().stream()
                    .filter(entry -> !entry.getValue().isAllowed())
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElse(null);
            case ANY_CAN_PASS:
                // If none allowed, return the first one
                return componentResults.keySet().iterator().next();
            case WEIGHTED_AVERAGE:
                // Return component with lowest score
                return componentResults.entrySet().stream()
                    .filter(entry -> !entry.getValue().isAllowed())
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElse(null);
            default:
                return null;
        }
    }
    
    /**
     * Create combination result with scoring information.
     */
    private CombinationResult createCombinationResult(CombinationLogic logic, 
                                                     Map<String, ComponentResult> componentResults,
                                                     Map<String, Double> weights) {
        Map<String, Double> componentScores = new HashMap<>();
        double overallScore = 0.0;
        
        switch (logic) {
            case ALL_MUST_PASS:
            case HIERARCHICAL_AND:
            case PRIORITY_BASED:
                // Score is 1.0 if all pass, 0.0 if any fail
                boolean allPass = componentResults.values().stream().allMatch(ComponentResult::isAllowed);
                overallScore = allPass ? 1.0 : 0.0;
                componentResults.forEach((name, result) -> 
                    componentScores.put(name, result.isAllowed() ? 1.0 : 0.0));
                break;
                
            case ANY_CAN_PASS:
                // Score is 1.0 if any pass, 0.0 if all fail
                boolean anyPass = componentResults.values().stream().anyMatch(ComponentResult::isAllowed);
                overallScore = anyPass ? 1.0 : 0.0;
                componentResults.forEach((name, result) -> 
                    componentScores.put(name, result.isAllowed() ? 1.0 : 0.0));
                break;
                
            case WEIGHTED_AVERAGE:
                // Calculate weighted average
                double totalWeight = 0.0;
                double weightedSum = 0.0;
                
                for (Map.Entry<String, ComponentResult> entry : componentResults.entrySet()) {
                    String name = entry.getKey();
                    ComponentResult result = entry.getValue();
                    double weight = weights != null ? weights.getOrDefault(name, 1.0) : 1.0;
                    
                    totalWeight += weight;
                    double score = result.isAllowed() ? 1.0 : 0.0;
                    weightedSum += score * weight;
                    componentScores.put(name, score);
                }
                
                overallScore = totalWeight > 0 ? weightedSum / totalWeight : 0.0;
                break;
        }
        
        return new CombinationResult(logic, overallScore, componentScores);
    }
    
    /**
     * Create simple composite response for non-composite requests.
     */
    private CompositeRateLimitResponse createSimpleCompositeResponse(String key, int tokens, boolean allowed) {
        Map<String, ComponentResult> componentResults = new HashMap<>();
        componentResults.put("default", new ComponentResult(allowed, allowed ? tokens : 0, tokens, "PRIMARY"));
        
        CombinationResult combinationResult = new CombinationResult(
            CombinationLogic.ALL_MUST_PASS, 
            allowed ? 1.0 : 0.0, 
            Map.of("default", allowed ? 1.0 : 0.0)
        );
        
        return new CompositeRateLimitResponse(
            key, tokens, allowed, componentResults, allowed ? null : "default", combinationResult
        );
    }
}