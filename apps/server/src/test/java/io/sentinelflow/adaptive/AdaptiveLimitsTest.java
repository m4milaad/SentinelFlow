package io.sentinelflow.adaptive;

import io.sentinelflow.adaptive.AdaptiveLimits.ManualLimit;
import io.sentinelflow.adaptive.HealthReports.Health;
import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.ratelimit.ConfigurationResolver;
import io.sentinelflow.ratelimit.RateLimitConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdaptiveLimitsTest {

    private static final RateLimitConfig CONFIG = new RateLimitConfig(100, 10);

    private final InMemorySharedStore store = new InMemorySharedStore();
    private final ConfigurationResolver configuration = mock(ConfigurationResolver.class);
    private final TrafficWatch traffic = new TrafficWatch(event -> { });
    private final AdaptiveLimits limits = limits(new AdaptiveSettings(true, 300_000, 0.7, 2, 10, 100_000));

    private AdaptiveLimits limits(AdaptiveSettings settings) {
        return new AdaptiveLimits(settings, configuration, traffic, store, new ObjectMapper());
    }

    @BeforeEach
    void setUp() {
        when(configuration.resolveConfig(anyString())).thenReturn(CONFIG);
    }

    private static HealthReport report(String instance, Double cpu, Double errors, Double slowest) {
        return new HealthReport("shop:*", instance, cpu, errors, slowest, null);
    }

    private int capacity(AdaptiveLimits of, String key) {
        return of.applyTo(key, configuration.resolveConfig(key)).getCapacity();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "0.9, -, -, OVERLOADED", "-, 0.06, -, OVERLOADED", "0.1, 0, 2500, OVERLOADED", "0.2, 0, -, ROOM",
        "0.2, 0, 400, ROOM", "0.2, 0, 600, SOME_ROOM", "0.4, 0.004, -, SOME_ROOM", "0.6, 0, -, NORMAL",
        "0.1, -, -, NORMAL", "-, -, -, NORMAL"
    })
    void roomNeedsProofAndOverloadDoesNot(Double cpu, Double errors, Double slowest, Health.Level level) {
        assertEquals(level, new Health(cpu, errors, slowest).level());
    }

    @Test
    void theWorstInstanceLowersTheLimitsOfItsServiceOnly() {
        traffic.record("shop:1", 1);
        traffic.record("blog:1", 1);
        limits.reportHealth(report("a", 0.1, 0.0, 20.0));
        limits.reportHealth(report("b", 0.95, 0.0, 20.0));
        limits.refresh();
        assertEquals(70, capacity(limits, "shop:1"));
        assertEquals(100, capacity(limits, "blog:1"));

        AdaptiveStatus status = limits.statusOf("shop:1");
        assertEquals("ADAPTIVE", status.adaptiveStatus().mode());
        assertEquals(new AdaptiveStatus.Limits(70, 7), status.currentLimits());
        assertEquals("CPU 95%, 0.0% failed, 95% answered within 20 ms", status.adaptiveStatus().reasoning().get("systemMetrics"));
        AdaptiveInfo info = limits.infoFor("shop:1");
        assertEquals(new AdaptiveStatus.Limits(100, 10), info.originalLimits());
        assertEquals(new AdaptiveStatus.Limits(70, 7), info.currentLimits());
        assertEquals("PT5M", info.nextEvaluationIn());
        assertNull(limits.infoFor("blog:1"));

        limits.reportHealth(report("b", 0.6, 0.0, 20.0));
        limits.refresh();
        assertEquals(100, capacity(limits, "shop:1"));
    }

    @Test
    void aServiceWithRoomGetsMore() {
        traffic.record("shop:1", 1);
        limits.reportHealth(report("a", 0.1, 0.0, null));
        limits.refresh();
        assertEquals(130, capacity(limits, "shop:1"));

        // With only some room, the rule is less sure than the setting asks for
        limits.reportHealth(report("a", 0.4, 0.0, null));
        limits.refresh();
        assertEquals(100, capacity(limits, "shop:1"));
        AdaptiveLimits bolder = limits(new AdaptiveSettings(true, 300_000, 0.6, 2, 10, 100_000));
        bolder.refresh();
        assertEquals(110, capacity(bolder, "shop:1"));
    }

    @Test
    void farMoreTrafficLowersTheLimitAndLessDoesNot() {
        for (int second = 1; second <= 300; second++) {
            traffic.record("more", second < 290 ? 20 : 45, second);
            traffic.record("less", second < 290 ? 20 : 1, second);
        }
        limits.evaluate();
        assertEquals(60, capacity(limits, "more"));
        assertEquals(100, capacity(limits, "less"));
        assertEquals("STATIC", limits.statusOf("less").adaptiveStatus().mode());
    }

    @Test
    void adjustmentsStayInTheAllowedRange() {
        traffic.record("shop:1", 1);
        limits.reportHealth(report("a", 0.95, null, null));
        when(configuration.resolveConfig("shop:1")).thenReturn(new RateLimitConfig(12, 1));
        limits.refresh();
        assertEquals(10, capacity(limits, "shop:1"), "the smallest capacity");
        assertEquals(1, limits.applyTo("shop:1", new RateLimitConfig(12, 1)).getRefillRate());

        when(configuration.resolveConfig("shop:1")).thenReturn(new RateLimitConfig(8, 1));
        limits.evaluate();
        assertEquals(8, capacity(limits, "shop:1"), "a small limit is never raised by lowering it");

        AdaptiveLimits careful = limits(new AdaptiveSettings(true, 300_000, 0.7, 1.1, 10, 100_000));
        when(configuration.resolveConfig("shop:1")).thenReturn(CONFIG);
        careful.refresh();
        assertEquals(90, capacity(careful, "shop:1"), "the largest change");
    }

    @Test
    void aChangedLimitIsNotAdjustedByOldNumbers() {
        traffic.record("shop:1", 1);
        limits.reportHealth(report("a", 0.95, null, null));
        limits.refresh();
        when(configuration.resolveConfig("shop:1")).thenReturn(new RateLimitConfig(500, 50));
        assertEquals(500, capacity(limits, "shop:1"));
        assertNull(limits.infoFor("shop:1"));
    }

    @Test
    void aManualLimitWinsReachesOtherInstancesAndSurvivesARestart() {
        traffic.record("shop:1", 1);
        limits.reportHealth(report("a", 0.95, null, null));
        limits.refresh();
        limits.setManualLimit("shop:1", new ManualLimit(500, 50, "sale"));
        assertNull(limits.infoFor("shop:1"));

        AdaptiveLimits off = limits(new AdaptiveSettings(false, 300_000, 0.7, 2, 10, 100_000));
        off.refresh();
        assertEquals(500, capacity(off, "shop:1"));
        assertEquals("OVERRIDE", off.statusOf("shop:1").adaptiveStatus().mode());
        assertEquals("Manual override: sale", off.statusOf("shop:1").adaptiveStatus().reasoning().get("decision"));
        assertEquals(Set.of("shop:1"), off.keysWithManualLimit());

        off.removeManualLimit("shop:1");
        limits.refresh();
        assertEquals(70, capacity(limits, "shop:1"));
        assertEquals("STATIC", off.statusOf("shop:1").adaptiveStatus().mode());
    }

    @Test
    void saysHowMuchItStillHasToLearn() {
        for (int second = 1; second <= 41; second++) {
            traffic.record("new", 1, second);
        }
        AdaptiveStatus.Details details = limits.statusOf("new").adaptiveStatus();
        assertEquals("LEARNING", details.mode());
        assertTrue(details.reasoning().get("decision").contains("30 of the 100"), details.toString());
    }
}
