package io.sentinelflow.adaptive;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * How a service that is protected by SentinelFlow is doing, as it says itself.
 *
 * @param keys              the rate limit keys whose requests end up at this service, such as "shop:*"
 * @param instance          tells several instances of the service apart. The worst one counts
 * @param cpuUtilization    0 to 1
 * @param errorRate         share of failed requests, 0 to 1
 * @param responseTimeP95Ms 95th percentile of the response time
 * @param reportedAt        set by SentinelFlow
 */
public record HealthReport(
        @NotBlank @Size(max = 200) String keys,
        @Size(max = 100) String instance,
        @DecimalMin("0") @DecimalMax("1") Double cpuUtilization,
        @DecimalMin("0") @DecimalMax("1") Double errorRate,
        @DecimalMin("0") Double responseTimeP95Ms,
        Instant reportedAt) {
}
