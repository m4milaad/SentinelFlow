package io.sentinelflow.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import io.sentinelflow.RedisTestContainerFactory;
import io.sentinelflow.TestHttp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestPropertySource(properties = {
        "ratelimiter.redis.enabled=true",
        "ratelimiter.capacity=5",
        "ratelimiter.refillRate=1"
})
class RedisCompatibilitySmokeTest {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_RESPONSE =
            new ParameterizedTypeReference<>() {
            };

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis =
            RedisTestContainerFactory.newRedisContainer(RedisTestContainerFactory.LEGACY_COMPATIBILITY_IMAGE);

    @LocalServerPort
    private int port;

    @Autowired
    private SentinelFlowService sentinelFlowService;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private final TestHttp restTemplate = new TestHttp();

    @BeforeEach
    void setUp() {
        sentinelFlowService.clearAllBuckets();
        redisTemplate.delete("compat:token");
        redisTemplate.delete("compat:leaky");
    }

    @Test
    void tokenBucketWorksWithRedis7() {
        RedisRateLimiter bucket = new RedisRateLimiter(redisTemplate,
            new RedisLimit("compat:token", RateLimitAlgorithm.TOKEN_BUCKET, 5, 1, 1));

        assertTrue(bucket.tryConsume(3));
        assertThat(bucket.getCurrentTokens()).isEqualTo(2);
        assertFalse(bucket.tryConsume(3));
    }

    @Test
    void leakyBucketWorksWithRedis7() {
        RedisLimit limit = new RedisLimit("compat:leaky", RateLimitAlgorithm.LEAKY_BUCKET, 5, 2, 1);
        RedisRateLimiter bucket = new RedisRateLimiter(redisTemplate, limit);

        try {
            assertTrue(bucket.tryConsume(2));
            assertThat(bucket.getUsed()).isEqualTo(2);

            RedisRateLimiter anotherInstance = new RedisRateLimiter(redisTemplate, limit);
            assertThat(anotherInstance.getUsed()).isEqualTo(2);
            assertThat(anotherInstance.getCurrentTokens()).isEqualTo(3);
        } finally {
            redisTemplate.delete("compat:leaky");
        }
    }

    @Test
    void distributedServiceSharesStateWithRedis7() {
        RateLimiterConfiguration config = new RateLimiterConfiguration();
        config.setCapacity(5);
        config.setRefillRate(1);

        ConfigurationResolver resolver = new ConfigurationResolver(config);
        SentinelFlowService instance1 = new SentinelFlowService(resolver, redisTemplate);
        SentinelFlowService instance2 = new SentinelFlowService(resolver, redisTemplate);

        assertTrue(instance1.isAllowed("compat:distributed", 3));
        assertTrue(instance2.isAllowed("compat:distributed", 2));
        assertFalse(instance1.isAllowed("compat:distributed", 1));
    }

    @Test
    void httpEndpointsWorkWithRedis7() {
        ResponseEntity<Map<String, Object>> rateLimitResponse = restTemplate.exchange(
                "http://localhost:" + port + "/api/ratelimit/check",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("key", "compat:http", "tokens", 1, "apiKey", "api-key-1")),
                MAP_RESPONSE
        );
        ResponseEntity<Map<String, Object>> healthResponse = restTemplate.exchange(
                "http://localhost:" + port + "/actuator/health",
                HttpMethod.GET,
                null,
                MAP_RESPONSE
        );

        assertThat(rateLimitResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rateLimitResponse.getBody()).isNotNull();
        assertThat(rateLimitResponse.getBody()).containsKey("allowed");

        assertThat(healthResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(healthResponse.getBody()).isNotNull();
        assertThat(healthResponse.getBody().get("status")).isEqualTo("UP");
    }
}
