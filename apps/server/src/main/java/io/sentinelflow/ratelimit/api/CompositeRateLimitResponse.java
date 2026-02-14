package io.sentinelflow.ratelimit.api;

import io.sentinelflow.ratelimit.CombinationLogic;
import io.sentinelflow.ratelimit.LimitResult;
import java.util.Map;

/**
 * Extended response for composite rate limiting that includes details
 * about individual component results and combination logic.
 */
public class CompositeRateLimitResponse extends RateLimitResponse {
    
    private final Map<String, ComponentResult> componentResults;
    private final String limitingComponent;
    private final CombinationResult combinationResult;
    
    public CompositeRateLimitResponse(String key, int tokensRequested, boolean allowed,
                                    Map<String, ComponentResult> componentResults,
                                    String limitingComponent,
                                    CombinationResult combinationResult) {
        super(key, tokensRequested, allowed);
        this.componentResults = componentResults;
        this.limitingComponent = limitingComponent;
        this.combinationResult = combinationResult;
    }
    
    public CompositeRateLimitResponse(String key, int tokensRequested, LimitResult result,
                                      Map<String, ComponentResult> componentResults,
                                      String limitingComponent,
                                      CombinationResult combinationResult) {
        super(key, tokensRequested, result);
        this.componentResults = componentResults;
        this.limitingComponent = limitingComponent;
        this.combinationResult = combinationResult;
    }

    /** Result for a single component within the composite rate limiter. */
    public record ComponentResult(boolean allowed, int currentTokens, int capacity, String scope) {
    }

    /** Overall combination result with scoring details. */
    public record CombinationResult(CombinationLogic logic, double overallScore, Map<String, Double> componentScores) {
    }

    public Map<String, ComponentResult> getComponentResults() {
        return componentResults;
    }
    
    public String getLimitingComponent() {
        return limitingComponent;
    }
    
    public CombinationResult getCombinationResult() {
        return combinationResult;
    }
    
    @Override
    public String toString() {
        return "CompositeRateLimitResponse{" +
                "key='" + getKey() + '\'' +
                ", tokensRequested=" + getTokensRequested() +
                ", allowed=" + isAllowed() +
                ", componentResults=" + componentResults +
                ", limitingComponent='" + limitingComponent + '\'' +
                ", combinationResult=" + combinationResult +
                '}';
    }
}