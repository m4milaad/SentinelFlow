package io.sentinelflow.monitoring;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * The result of one load test. Times are in milliseconds.
 *
 * @param testName    runs with the same name are compared
 * @param successRate in percent
 * @param timestamp   in UTC. Now if it is missing
 */
public record PerformanceRun(
    @NotBlank String testName,
    @NotNull @PositiveOrZero Double averageResponseTime,
    @NotNull @PositiveOrZero Double maxResponseTime,
    @NotNull @PositiveOrZero Double throughputPerSecond,
    @NotNull @PositiveOrZero Double successRate,
    LocalDateTime timestamp,
    String commitHash,
    String buildNumber,
    String environment) {

    public PerformanceRun {
        if (timestamp == null) {
            timestamp = LocalDateTime.now(ZoneOffset.UTC);
        }
    }
}
