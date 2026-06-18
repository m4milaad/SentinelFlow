package io.sentinelflow.loadtest;

import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * @param keyPrefix each client checks a key of its own: prefix:0, prefix:1 and so on
 * @param rate      requests per second at the peak of the pattern
 * @param clients   how many requests can be under way at the same time
 * @param algorithm used instead of the configured one, null to keep it
 * @param headers   sent with every request, may be null
 */
public record LoadTestSettings(
    @NotBlank @Size(max = 200) String keyPrefix,
    @Min(1) @Max(10_000) int rate,
    @Min(1) @Max(300) int seconds,
    @Min(1) @Max(100) int clients,
    @Min(1) @Max(1_000_000) int tokens,
    @NotNull Pattern pattern,
    @Min(10) @Max(30_000) int timeoutMs,
    RateLimitAlgorithm algorithm,
    @Size(max = 20) Map<String, String> headers) {

    public LoadTestSettings {
        headers = headers == null ? null : Map.copyOf(headers);
    }

    public enum Pattern {
        STEADY, RAMP, STEPS, SPIKE, BURST;

        /** Share of the full rate at a moment between 0 (start) and 1 (end). */
        double shareAt(double progress) {
            return switch (this) {
                case STEADY, BURST -> 1;
                case RAMP -> progress;
                case STEPS -> Math.min(5, Math.floor(progress * 5) + 1) / 5;
                case SPIKE -> progress >= 0.4 && progress < 0.6 ? 1 : 0.2;
            };
        }
    }
}
