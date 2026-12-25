package io.sentinelflow.ratelimit;

import io.sentinelflow.models.DefaultConfigRequest;
import io.sentinelflow.ratelimit.RateLimiterConfiguration.KeyConfig;
import io.sentinelflow.storage.InMemorySharedStore;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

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
}
