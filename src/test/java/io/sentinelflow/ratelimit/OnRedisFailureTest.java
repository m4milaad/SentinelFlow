package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.SentinelFlowService.OnRedisFailure;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class OnRedisFailureTest {

    private final ConfigurationResolver resolver = new ConfigurationResolver(new RateLimiterConfiguration());
    private final RateLimitConfig config = new RateLimitConfig(2, 1);

    @SuppressWarnings("unchecked")
    private SentinelFlowService withoutRedis(OnRedisFailure onFailure) {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class, invocation -> {
            throw new RedisConnectionFailureException("down");
        });
        return new SentinelFlowService(resolver, redis, onFailure);
    }

    private GroupResult group(SentinelFlowService service) {
        return service.withBackend(backend -> backend.check("key", 1, List.of(new CompositeRateLimitConfig.LimitDefinition(
            "one", RateLimitAlgorithm.TOKEN_BUCKET, 1, 1)), CombinationLogic.ALL_MUST_PASS));
    }

    @Test
    void localKeepsLimiting() {
        SentinelFlowService service = withoutRedis(OnRedisFailure.LOCAL);
        assertTrue(service.check("key", 2, config).allowed());
        assertFalse(service.check("key", 1, config).allowed());
        assertTrue(group(service).overall().allowed());
        assertFalse(group(service).overall().allowed());
    }

    @Test
    void allowLetsEverythingPass() {
        SentinelFlowService service = withoutRedis(OnRedisFailure.ALLOW);
        assertTrue(service.check("key", 2, config).allowed());
        assertTrue(service.check("key", 2, config).allowed());
        assertTrue(service.isAllowed("key", 2, config));
        assertTrue(group(service).overall().allowed());
        assertTrue(group(service).overall().allowed());
    }

    @Test
    void blockRefusesEverythingAndSaysWhenToRetry() {
        SentinelFlowService service = withoutRedis(OnRedisFailure.BLOCK);
        assertEquals(LimitResult.refused(2, 5000), service.check("key", 1, config));
        assertFalse(service.isAllowed("key", 1, config));
        assertFalse(group(service).overall().allowed());
    }
}
