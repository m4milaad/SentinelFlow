package io.sentinelflow.monitoring;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "metrics-controller", description = "What this instance counted")
public class MetricsController {

    private final MetricsService metrics;

    public MetricsController(MetricsService metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/metrics")
    @Operation(summary = "Allowed and refused requests since the start, in total and for the keys of the last hour",
        description = "Prometheus reads /actuator/prometheus instead")
    public MetricsResponse metrics() {
        return metrics.getMetrics();
    }
}
