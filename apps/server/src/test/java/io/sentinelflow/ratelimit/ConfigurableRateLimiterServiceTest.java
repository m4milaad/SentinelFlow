package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.RateLimiterConfiguration.KeyConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The limits of keys and patterns are the ones the service really enforces. */
class ConfigurableRateLimiterServiceTest {

    private final RateLimiterConfiguration configuration = new RateLimiterConfiguration();
    private final ConfigurationResolver resolver = new ConfigurationResolver(configuration);
    private final RateLimiterService service = new RateLimiterService(resolver, configuration);

    private static KeyConfig limit(int capacity) {
        KeyConfig limit = new KeyConfig();
        limit.setCapacity(capacity);
        limit.setRefillRate(1);
        return limit;
    }

    @BeforeEach
    void setUp() {
        configuration.setRefillRate(1);
        configuration.setKeys(Map.of("premium_user", limit(20), "api:special", limit(50), "partial", limit(25)));
        configuration.setPatterns(Map.of("api:*", limit(100), "user:*", limit(15), "*:admin", limit(200)));
    }

    @AfterEach
    void tearDown() {
        service.shutdown();
    }

    private int admitted(String key) {
        int admitted = 0;
        while (admitted < 1000 && service.isAllowed(key, 1)) {
            admitted++;
        }
        return admitted;
    }

    @ParameterizedTest(name = "{0} may make {1} requests")
    @CsvSource({"regular, 10", "premium_user, 20", "partial, 25", "api:special, 50", "api:service1, 100",
        "user:123, 15", "system:admin, 200"})
    void eachKeyIsHeldToItsLimit(String key, int capacity) {
        assertEquals(capacity, admitted(key));
    }

    @Test
    void keysOfOnePatternHaveBucketsOfTheirOwn() {
        assertEquals(100, admitted("api:service1"));
        assertEquals(100, admitted("api:service2"));
    }

    @Test
    void clearingTheBucketsAlsoForgetsTheResolvedLimits() {
        assertEquals(20, admitted("premium_user"));
        configuration.putKey("premium_user", limit(30));

        service.clearBuckets();

        assertEquals(0, service.getBucketCount());
        assertEquals(0, resolver.getCacheSize());
        assertEquals(30, admitted("premium_user"));
    }
}
