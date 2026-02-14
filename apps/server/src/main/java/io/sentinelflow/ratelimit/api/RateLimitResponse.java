package io.sentinelflow.ratelimit.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.sentinelflow.adaptive.AdaptiveInfo;
import io.sentinelflow.ratelimit.LimitResult;

public class RateLimitResponse {
    private final String key;
    private final int tokensRequested;
    private final boolean allowed;
    private final LimitResult result;
    private final AdaptiveInfo adaptiveInfo;

    /** For answers that no limit gave, such as an invalid API key. */
    public RateLimitResponse(String key, int tokensRequested, boolean allowed) {
        this(key, tokensRequested, allowed, null, null);
    }

    public RateLimitResponse(String key, int tokensRequested, LimitResult result) {
        this(key, tokensRequested, result, null);
    }

    public RateLimitResponse(String key, int tokensRequested, LimitResult result, AdaptiveInfo adaptiveInfo) {
        this(key, tokensRequested, result.allowed(), result, adaptiveInfo);
    }

    private RateLimitResponse(String key, int tokensRequested, boolean allowed, LimitResult result,
                              AdaptiveInfo adaptiveInfo) {
        this.key = key;
        this.tokensRequested = tokensRequested;
        this.allowed = allowed;
        this.result = result;
        this.adaptiveInfo = adaptiveInfo;
    }

    public String getKey() {
        return key;
    }

    public int getTokensRequested() {
        return tokensRequested;
    }

    public boolean isAllowed() {
        return allowed;
    }

    /** Capacity of the limit that decided. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Integer getLimit() {
        return result != null ? result.limit() : null;
    }

    /** Tokens left after this check. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Integer getRemaining() {
        return result != null ? result.remaining() : null;
    }

    /** When a refused request can pass. Absent when it asks for more than the limit ever holds. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Long getRetryAfterMs() {
        return result != null && !allowed && result.retryAfterMs() >= 0 ? result.retryAfterMs() : null;
    }

    /** When the limit is unused again. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Long getResetAfterMs() {
        return result != null && result.resetAfterMs() >= 0 ? result.resetAfterMs() : null;
    }

    /** True when the request passed only because its limit is in test mode. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Boolean getWouldBlock() {
        return result != null && result.wouldBlock() ? true : null;
    }

    public AdaptiveInfo getAdaptiveInfo() {
        return adaptiveInfo;
    }
}
