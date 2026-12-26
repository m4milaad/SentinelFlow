package io.sentinelflow.models;

import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.RateLimitConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EqualityTest {

    private static void check(Object value, Object same, Object different) {
        assertTrue(value.equals(value));
        assertEquals(value, same);
        assertEquals(value.hashCode(), same.hashCode());
        assertFalse(value.equals(different));
        assertFalse(value.equals(null));
        assertFalse(value.equals("text"));
    }

    private static RateLimitConfig limit(int capacity) {
        return new RateLimitConfig(capacity, 1, 60_000, RateLimitAlgorithm.TOKEN_BUCKET);
    }

    @Test
    void comparesByValue() {
        check(limit(10), limit(10), limit(20));
        check(new GeographicRateLimitConfig("rule", "*", "DE", limit(10)),
            new GeographicRateLimitConfig("rule", "*", "DE", limit(10)),
            new GeographicRateLimitConfig("rule", "*", "FR", limit(10)));
        check(GeoLocation.builder().countryCode("DE").build(), GeoLocation.builder().countryCode("DE").build(),
            GeoLocation.builder().countryCode("FR").build());
    }
}
