package io.sentinelflow.integration;

import io.sentinelflow.TestcontainersConfiguration;
import io.sentinelflow.adaptive.AdaptiveRateLimitEngine;
import io.sentinelflow.adaptive.AdaptiveRateLimitEngine.AdaptationOverride;
import io.sentinelflow.ratelimit.ConfigurationResolver;
import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.ratelimit.RateLimiterConfiguration;
import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.ratelimit.SentinelFlowService;
import io.sentinelflow.security.abuse.BlockedKeyStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The whole /check path against a real Redis.
 */
@SpringBootTest(properties = {
    "ratelimiter.redis.enabled=true",
    "ratelimiter.geographic.enabled=true",
    "sentinel.abuse-mitigation.enabled=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RateLimitCheckRedisIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private RateLimiterService service;
    @Autowired
    private RateLimiterConfiguration configuration;
    @Autowired
    private ConfigurationResolver resolver;
    @Autowired
    private RedisTemplate<String, Object> redisTemplate;
    @Autowired
    private AdaptiveRateLimitEngine adaptiveEngine;
    @Autowired
    private BlockedKeyStore blockedKeyStore;
    @Autowired
    private io.sentinelflow.geo.GeographicConfigurationResolver geoRules;

    private final String key = "it-" + UUID.randomUUID();

    private int check(String body) throws Exception {
        return mockMvc.perform(post("/api/ratelimit/check").contentType(MediaType.APPLICATION_JSON).content(body))
            .andReturn().getResponse().getStatus();
    }

    private int checkKey(String checkedKey, int tokens) throws Exception {
        return check("{\"key\":\"%s\",\"tokens\":%d,\"apiKey\":\"api-key-1\"}".formatted(checkedKey, tokens));
    }

    private void limit(String pattern, int capacity, int refillRate) {
        RateLimiterConfiguration.KeyConfig config = new RateLimiterConfiguration.KeyConfig();
        config.setCapacity(capacity);
        config.setRefillRate(refillRate);
        configuration.putPattern(pattern, config);
        resolver.clearCache();
    }

    @Test
    void configuredLimitsApplyAndAreSharedWithOtherInstances() throws Exception {
        limit(key + "*", 3, 1);

        assertEquals(200, checkKey(key, 2));

        RateLimiterService otherInstance = new RateLimiterService(resolver, configuration);
        otherInstance.setDistributedService(new SentinelFlowService(resolver, redisTemplate));
        assertTrue(otherInstance.isAllowed(key, 1));
        assertFalse(otherInstance.isAllowed(key, 1));
        otherInstance.shutdown();

        assertEquals(429, checkKey(key, 1));
    }

    @Test
    void changedLimitAppliesToAnExistingKeyWithoutGivingItsQuotaBack() throws Exception {
        limit(key + "*", 5, 1);
        assertEquals(200, checkKey(key, 5));
        limit(key + "*", 6, 1);
        assertEquals(429, checkKey(key, 5));
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void everyAlgorithmLimits(RateLimitAlgorithm algorithm) {
        RateLimitConfig config = new RateLimitConfig(4, 1, 60_000, algorithm);
        int allowed = 0;
        for (int i = 0; i < 8; i++) {
            allowed += service.isAllowed(key, 1, config) ? 1 : 0;
        }
        // COMPOSITE also allows at most half the capacity within one second
        int expected = algorithm == RateLimitAlgorithm.COMPOSITE ? 2 : 4;
        assertTrue(allowed >= expected && allowed <= expected + 1, algorithm + " allowed " + allowed);
    }

    @Test
    void slidingWindowOpensAgainAfterOneSecond() throws Exception {
        RateLimitConfig config = new RateLimitConfig(2, 1, 60_000, RateLimitAlgorithm.SLIDING_WINDOW);
        assertTrue(service.isAllowed(key, 2, config));
        assertFalse(service.isAllowed(key, 1, config));
        Thread.sleep(1100);
        assertTrue(service.isAllowed(key, 2, config));
    }

    @Test
    void frequentlyCheckedBucketStillRefills() throws Exception {
        RateLimitConfig config = new RateLimitConfig(2, 2, 60_000, RateLimitAlgorithm.TOKEN_BUCKET);
        assertTrue(service.isAllowed(key, 2, config));
        boolean allowedAgain = false;
        for (int i = 0; i < 20 && !allowedAgain; i++) {
            Thread.sleep(100); // each check sees only a fraction of a token come back
            allowedAgain = service.isAllowed(key, 1, config);
        }
        assertTrue(allowedAgain);
    }

    @Test
    void compositeDefinitionKeepsItsStateBetweenRequests() throws Exception {
        String body = """
            {"key":"%s","tokens":1,"apiKey":"api-key-1","algorithm":"COMPOSITE","compositeConfig":{"limits":[
              {"name":"burst","algorithm":"FIXED_WINDOW","capacity":2,"refillRate":1},
              {"name":"total","algorithm":"TOKEN_BUCKET","capacity":100,"refillRate":1}]}}""".formatted(key);
        assertEquals(200, check(body));
        assertEquals(200, check(body));
        assertEquals(429, check(body));
        assertEquals(400, check(body.replace("\"total\"", "\"burst\"")));

        String otherKey = body.replace(key, key + ":x");
        assertEquals(200, check(otherKey.replace("\"tokens\":1", "\"tokens\":2")));
        assertTrue(service.removeKey(key));
        assertFalse(service.removeKey(key));
        assertEquals(200, check(body));
        assertEquals(429, check(otherKey));
    }

    @Test
    void manualOverrideIsEnforced() throws Exception {
        adaptiveEngine.setOverride(key, new AdaptationOverride(1, 1, "test"));
        assertEquals(200, checkKey(key, 1));
        assertEquals(429, checkKey(key, 1));
        adaptiveEngine.removeOverride(key);
    }

    @Test
    void geographicRuleEnforcesItsOwnLimitAndIsChargedOnce() throws Exception {
        io.sentinelflow.models.GeographicRateLimitConfig rule = new io.sentinelflow.models.GeographicRateLimitConfig(
            "us", key + "*", "US", new RateLimitConfig(2, 1, 60_000, RateLimitAlgorithm.FIXED_WINDOW));
        rule.setId(key);
        geoRules.addGeographicRule(rule);
        String body = """
            {"key":"%s","tokens":1,"apiKey":"api-key-1","clientInfo":{"headers":{"CF-IPCountry":"US"}}}""".formatted(key);
        try {
            assertEquals(200, check(body));
            assertEquals(200, check(body));
            assertEquals(429, check(body));
        } finally {
            geoRules.removeGeographicRule(key);
        }
        // No rule applies any more: the standard limit of 10 is untouched and charged once
        assertEquals(200, checkKey(key, 6));
        assertEquals(200, checkKey(key, 4));
    }

    @Test
    void blockedKeyIsRefusedUntilUnblocked() throws Exception {
        blockedKeyStore.blockKey(key, Duration.ofMinutes(1), "test reason");
        assertEquals(429, checkKey(key, 1));
        List<BlockedKeyStore.BlockedKeyInfo> blocked = blockedKeyStore.getBlockedKeys();
        assertTrue(blocked.stream().anyMatch(b -> b.key().equals(key) && b.reason().equals("test reason")), blocked.toString());
        blockedKeyStore.unblockKey(key);
        assertEquals(200, checkKey(key, 1));
    }

    @Test
    void removingAKeyResetsItEverywhere() throws Exception {
        assertEquals(200, checkKey(key, 10));
        assertEquals(429, checkKey(key, 5));
        assertTrue(service.removeKey(key));
        assertEquals(200, checkKey(key, 10));
    }
}
