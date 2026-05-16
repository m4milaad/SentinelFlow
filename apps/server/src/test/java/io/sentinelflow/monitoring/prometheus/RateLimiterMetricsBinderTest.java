package io.sentinelflow.monitoring.prometheus;

import io.sentinelflow.monitoring.MetricsService;
import io.sentinelflow.ratelimit.RateLimiterService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimiterMetricsBinderTest {

    private MeterRegistry registry;
    private MetricsService metricsService;
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metricsService = mock(MetricsService.class);
        rateLimiterService = new RateLimiterService(100, 10);
    }

    @Test
    void bindTo_RegistersExpectedMeters() {
        RateLimiterMetricsBinder binder = new RateLimiterMetricsBinder(metricsService, rateLimiterService);
        binder.bindTo(registry);

        // Verify all expected meters are registered
        assertNotNull(registry.find("sentinel_active_keys").gauge(),
            "sentinel_active_keys gauge should be registered");
        assertNotNull(registry.find("sentinel_requests_allowed_total").functionCounter(),
            "sentinel_requests_allowed_total counter should be registered");
        assertNotNull(registry.find("sentinel_requests_denied_total").functionCounter(),
            "sentinel_requests_denied_total counter should be registered");
        assertNotNull(registry.find("sentinel_redis_connected").gauge(),
            "sentinel_redis_connected gauge should be registered");
    }

    @Test
    void activeKeysGauge_ReflectsRateLimiterState() {
        RateLimiterMetricsBinder binder = new RateLimiterMetricsBinder(metricsService, rateLimiterService);
        binder.bindTo(registry);

        // Initially no keys
        assertEquals(0.0, registry.find("sentinel_active_keys").gauge().value());

        // Add traffic to create buckets
        rateLimiterService.isAllowed("key1", 1);
        rateLimiterService.isAllowed("key2", 1);

        assertEquals(2.0, registry.find("sentinel_active_keys").gauge().value());
    }

    @Test
    void requestCounters_ReflectMetricsServiceState() {
        RateLimiterMetricsBinder binder = new RateLimiterMetricsBinder(metricsService, rateLimiterService);
        binder.bindTo(registry);

        // Initially zero
        assertEquals(0.0, registry.find("sentinel_requests_allowed_total").functionCounter().count());
        assertEquals(0.0, registry.find("sentinel_requests_denied_total").functionCounter().count());

        // Record some metrics
        when(metricsService.getTotalAllowedRequests()).thenReturn(2L);
        when(metricsService.getTotalDeniedRequests()).thenReturn(1L);
        when(metricsService.getTotalWouldBlockRequests()).thenReturn(1L);

        assertEquals(2.0, registry.find("sentinel_requests_allowed_total").functionCounter().count());
        assertEquals(1.0, registry.find("sentinel_requests_denied_total").functionCounter().count());
        assertEquals(1.0, registry.find("sentinel_requests_would_block_total").functionCounter().count());
    }

    @Test
    void redisConnectedGauge_ReflectsState() {
        RateLimiterMetricsBinder binder = new RateLimiterMetricsBinder(metricsService, rateLimiterService);
        binder.bindTo(registry);

        // Default is disconnected
        assertEquals(0.0, registry.find("sentinel_redis_connected").gauge().value());

        // Simulate connection
        when(metricsService.isRedisConnected()).thenReturn(true);
        assertEquals(1.0, registry.find("sentinel_redis_connected").gauge().value());
    }
}
