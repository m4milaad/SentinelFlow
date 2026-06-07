package io.sentinelflow.adaptive;

import io.sentinelflow.ratelimit.RateLimitConfig;

import java.time.Instant;
import java.util.Map;

/** The limits of a key right now, and why they are like that. */
public record AdaptiveStatus(String key, Limits currentLimits, Details adaptiveStatus, Instant timestamp) {

    public record Limits(int capacity, int refillRate) {
        static Limits of(RateLimitConfig config) {
            return new Limits(config.getCapacity(), config.getRefillRate());
        }
    }

    /**
     * @param mode              STATIC, LEARNING, ADAPTIVE or OVERRIDE
     * @param recommendedLimits always the current ones, a recommendation is applied at once
     */
    public record Details(String mode, double confidence, Limits recommendedLimits, Map<String, String> reasoning) {
        public Details {
            reasoning = Map.copyOf(reasoning);
        }
    }
}
