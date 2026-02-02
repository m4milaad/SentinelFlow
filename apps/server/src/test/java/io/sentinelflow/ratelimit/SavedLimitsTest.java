package io.sentinelflow.ratelimit;

import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.ratelimit.RateLimiterConfiguration.KeyConfig;
import io.sentinelflow.ratelimit.api.DefaultConfigRequest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedLimitsTest {

    private final InMemorySharedStore store = new InMemorySharedStore();
    private final Instance first = new Instance();

    /** A server that starts with "fixed" and "api:*" in application.properties. */
    private class Instance {
        final RateLimiterConfiguration configuration = new RateLimiterConfiguration();
        final ConfigurationResolver resolver = new ConfigurationResolver(configuration);
        final SavedLimits limits;

        Instance() {
            configuration.putKey("fixed", limit(5));
            configuration.putPattern("api:*", limit(50));
            limits = new SavedLimits(store, new ObjectMapper(), configuration, resolver);
            limits.reload();
        }

        int capacity(String key) {
            return resolver.resolveConfig(key).getCapacity();
        }
    }

    private static KeyConfig limit(int capacity) {
        KeyConfig limit = new KeyConfig();
        limit.setCapacity(capacity);
        limit.setRefillRate(1);
        limit.setAlgorithm(RateLimitAlgorithm.SLIDING_WINDOW);
        return limit;
    }

    @Test
    void changesSurviveARestart() {
        first.limits.putKey("user:1", limit(100));
        first.limits.putKey("fixed", limit(7));
        first.limits.putPattern("user:*", limit(20));

        Instance restarted = new Instance();
        assertEquals(100, restarted.capacity("user:1"));
        assertEquals(20, restarted.capacity("user:2"));
        assertEquals(7, restarted.capacity("fixed"));
        assertEquals(50, restarted.capacity("api:x"));
        assertEquals(RateLimitAlgorithm.SLIDING_WINDOW, restarted.resolver.resolveConfig("user:1").getAlgorithm());
    }

    @Test
    void aWindowBelongsToItsAlgorithm() {
        KeyConfig hourly = limit(5);
        hourly.setWindowSeconds(3600);
        first.limits.putKey("hourly", hourly);
        KeyConfig inherits = limit(6);
        inherits.setAlgorithm(null);
        first.limits.putKey("inherits", inherits);
        DefaultConfigRequest daily = new DefaultConfigRequest(30, null, null);
        daily.setAlgorithm(RateLimitAlgorithm.FIXED_WINDOW);
        daily.setWindowSeconds(86_400);
        first.limits.changeDefault(daily);

        ConfigurationResolver resolver = new Instance().resolver;
        assertEquals(3_600_000, resolver.resolveConfig("hourly").windowMs());
        assertEquals(86_400_000, resolver.resolveConfig("inherits").windowMs());
        assertEquals(86_400_000, resolver.resolveConfig("other").windowMs());
        assertEquals(1000, resolver.resolveConfig("fixed").windowMs());
    }

    @Test
    void changesReachRunningInstances() {
        Instance second = new Instance();
        assertEquals(10, second.capacity("user:1"));
        first.limits.putKey("user:1", limit(100));
        second.limits.reload();
        assertEquals(100, second.capacity("user:1"));
        first.limits.removeKey("user:1");
        second.limits.reload();
        assertEquals(10, second.capacity("user:1"));
    }

    @Test
    void removingReportsWhatAnotherInstanceSavedOrRemoved() {
        Instance second = new Instance();
        first.limits.putKey("user:1", limit(100));
        assertTrue(second.limits.removeKey("user:1"));
        assertFalse(first.limits.removeKey("user:1"));
        assertTrue(second.limits.removeKey("fixed"));
        assertFalse(first.limits.removeKey("fixed"));
    }

    @Test
    void removedLimitsFromThePropertiesStayRemoved() {
        assertTrue(first.limits.removeKey("fixed"));
        assertFalse(first.limits.removeKey("fixed"));
        first.limits.removePattern("api:*");
        Instance restarted = new Instance();
        assertEquals(10, restarted.capacity("fixed"));
        assertEquals(10, restarted.capacity("api:x"));

        restarted.limits.putKey("fixed", limit(9));
        assertEquals(9, new Instance().capacity("fixed"));
    }

    @Test
    void onlyChangedDefaultsAreSaved() {
        first.limits.changeDefault(new DefaultConfigRequest(30, null, null));
        Instance restarted = new Instance();
        RateLimitConfig expected = new RateLimitConfig(30, 2, 60000, RateLimitAlgorithm.TOKEN_BUCKET);
        assertEquals(expected, restarted.configuration.getDefaultConfig());
    }

    @Test
    void anUnreadableLimitDoesNotStopTheOthers() {
        store.put("limits:keys", "broken", "{");
        first.limits.putKey("user:1", limit(100));
        assertEquals(100, new Instance().capacity("user:1"));
    }

    @Test
    void anUnreadableDefaultFieldDoesNotSpoilTheOthers() {
        Map.of("capacity", "many", "refillRate", "7", "cleanupIntervalMs", "soon", "algorithm", "NONE",
                "testMode", "true", "windowSeconds", "60")
            .forEach((field, value) -> store.put("limits:default", field, value));

        assertEquals(new RateLimitConfig(10, 7, 60000, RateLimitAlgorithm.TOKEN_BUCKET, true, 60),
            new Instance().configuration.getDefaultConfig());
    }

    /** Version 2.1.0 had no windowSeconds, older ones no testMode. */
    @Test
    void limitsSavedByEarlierVersionsStillLoad() {
        Map.of("capacity", "30", "refillRate", "3", "cleanupIntervalMs", "5000", "algorithm", "FIXED_WINDOW")
            .forEach((field, value) -> store.put("limits:default", field, value));
        store.put("limits:keys", "user:1",
            "{\"capacity\":100,\"refillRate\":4,\"cleanupIntervalMs\":null,\"algorithm\":null,\"testMode\":true}");
        store.put("limits:patterns", "old:*", "{\"capacity\":8,\"refillRate\":2,\"somethingElse\":1}");
        store.put("limits:keys", "fixed", "null");

        ConfigurationResolver resolver = new Instance().resolver;
        assertEquals(new RateLimitConfig(100, 4, 5000, RateLimitAlgorithm.FIXED_WINDOW, true),
            resolver.resolveConfig("user:1"));
        assertEquals(new RateLimitConfig(8, 2, 5000, RateLimitAlgorithm.FIXED_WINDOW), resolver.resolveConfig("old:x"));
        assertEquals(new RateLimitConfig(30, 3, 5000, RateLimitAlgorithm.FIXED_WINDOW),
            resolver.resolveConfig("fixed"));
    }

    @Test
    void whileSavedLimitsAreAppliedNoRequestSeesAMixture() {
        AtomicBoolean done = new AtomicBoolean();
        CompletableFuture<Void> reader = CompletableFuture.runAsync(() -> {
            while (!done.get()) {
                RateLimitConfig seen = first.configuration.getDefaultConfig();
                // 10 and 2 from the properties, otherwise both saved numbers are the same
                assertTrue(seen.getCapacity() == seen.getRefillRate() || seen.getRefillRate() == 2, seen::toString);
            }
        });
        for (int i = 0; i < 20_000; i++) {
            String number = String.valueOf(100 + i);
            store.put("limits:default", "capacity", number);
            store.put("limits:default", "refillRate", number);
            first.limits.reload();
        }
        done.set(true);
        reader.join();
    }
}
