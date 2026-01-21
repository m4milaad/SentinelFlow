package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.api.CompositeRateLimitResponse;
import io.sentinelflow.ratelimit.api.CompositeRateLimitResponse.CombinationResult;
import io.sentinelflow.ratelimit.api.CompositeRateLimitResponse.ComponentResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Service for handling composite rate limiting operations.
 * Provides detailed results for each component in the composite rate limiter.
 */
@Service
public class CompositeRateLimiterService {
    
    private final RateLimiterService rateLimiterService;
    // Holds the component limiters when Redis is disabled
    private final InMemoryRateLimiterBackend localBackend;
    private SentinelFlowService distributedService;
    
    public CompositeRateLimiterService(RateLimiterService rateLimiterService, InMemoryRateLimiterBackend localBackend) {
        this.rateLimiterService = rateLimiterService;
        this.localBackend = localBackend;
    }
    
    /**
     * Check composite rate limits with detailed component results.
     */
    public CompositeRateLimitResponse checkCompositeRateLimit(String key, int tokens, CompositeRateLimitConfig config) {
        if (config == null) {
            // Fall back to regular rate limiting if no composite config provided
            return createSimpleCompositeResponse(key, tokens, rateLimiterService.check(key, tokens));
        }
        
        List<CompositeRateLimitConfig.LimitDefinition> limits = config.limitsToCheck();
        return distributedService != null
            ? distributedService.withBackend(backend -> check(backend, key, tokens, config.getCombinationLogic(), limits))
            : check(localBackend, key, tokens, config.getCombinationLogic(), limits);
    }

    @Autowired(required = false)
    public void setDistributedService(SentinelFlowService distributedService) {
        this.distributedService = distributedService;
    }

    private CompositeRateLimitResponse check(RateLimiterBackend backend, String key, int tokens,
                                             CombinationLogic logic,
                                             List<CompositeRateLimitConfig.LimitDefinition> limits) {
        GroupResult result = backend.check(key, tokens, limits, logic);
        boolean allowed = result.overall().allowed();

        Map<String, ComponentResult> componentResults = new LinkedHashMap<>();
        // A HashMap, as its order is the order of the fields in the answer
        Map<String, Double> scores = new HashMap<>();
        String limiting = null;
        double totalWeight = 0;
        double passingWeight = 0;
        for (int i = 0; i < limits.size(); i++) {
            CompositeRateLimitConfig.LimitDefinition limit = limits.get(i);
            GroupResult.Part part = result.parts().get(i);
            componentResults.put(limit.getName(),
                new ComponentResult(part.hasRoom(), part.before(), part.capacity(), limit.getScope()));
            scores.put(limit.getName(), part.hasRoom() ? 1.0 : 0.0);
            totalWeight += limit.getWeight();
            if (part.hasRoom()) {
                passingWeight += limit.getWeight();
            } else if (!allowed && limiting == null) {
                limiting = limit.getName();
            }
        }
        double passed = allowed ? 1.0 : 0.0;
        double overallScore = logic == CombinationLogic.WEIGHTED_AVERAGE ? passingWeight / totalWeight : passed;
        return new CompositeRateLimitResponse(key, tokens, result.overall(), componentResults, limiting,
            new CombinationResult(logic, overallScore, scores));
    }

    /**
     * Create simple composite response for non-composite requests.
     */
    private CompositeRateLimitResponse createSimpleCompositeResponse(String key, int tokens, LimitResult result) {
        boolean allowed = result.allowed();
        Map<String, ComponentResult> componentResults = new HashMap<>();
        componentResults.put("default", new ComponentResult(allowed, allowed ? tokens : 0, tokens, "PRIMARY"));
        
        CombinationResult combinationResult = new CombinationResult(
            CombinationLogic.ALL_MUST_PASS, 
            allowed ? 1.0 : 0.0, 
            Map.of("default", allowed ? 1.0 : 0.0)
        );
        
        return new CompositeRateLimitResponse(
            key, tokens, result, componentResults, allowed ? null : "default", combinationResult
        );
    }
}