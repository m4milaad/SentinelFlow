package io.sentinelflow.ratelimit;

import io.sentinelflow.RedisTestContainerFactory;
import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.ratelimit.CompositeRateLimitConfig.LimitDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A Redis Cluster refuses scripts and transactions over keys of different slots, also when it has only this one node.
 */
@SpringBootTest(properties = "ratelimiter.redis.enabled=true")
@Testcontainers
class RedisClusterTest {

    // Without the last setting Redis wants TLS between the nodes, of which there is only one here
    @Container
    private static final GenericContainer<?> REDIS = RedisTestContainerFactory.newRedisContainer()
        .withCommand("redis-server", "--port", "6379", "--cluster-enabled", "yes", "--cluster-bus-port-protected-mode", "no");

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;
    @Autowired
    private SharedStore store;

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) throws Exception {
        String host = REDIS.getHost().equals("localhost") ? "127.0.0.1" : REDIS.getHost();
        String port = REDIS.getMappedPort(6379).toString();
        cli("config", "set", "cluster-announce-ip", host);
        cli("config", "set", "cluster-announce-port", port);
        cli("cluster", "addslotsrange", "0", "16383");
        for (int i = 0; i < 100 && !cli("cluster", "info").contains("cluster_state:ok"); i++) {
            Thread.sleep(100);
        }
        registry.add("spring.data.redis.cluster.nodes", () -> host + ":" + port);
    }

    private static String cli(String... command) throws Exception {
        String[] all = new String[command.length + 1];
        all[0] = "redis-cli";
        System.arraycopy(command, 0, all, 1, command.length);
        return REDIS.execInContainer(all).getStdout();
    }

    @Test
    void checksSeveralLimitsAndForgetsThem() {
        RedisRateLimiterBackend backend = new RedisRateLimiterBackend(redisTemplate);
        List<LimitDefinition> limits = List.of(
            new LimitDefinition("own", RateLimitAlgorithm.TOKEN_BUCKET, null, 5, 1, 1.0, 0, null, null),
            new LimitDefinition("company", RateLimitAlgorithm.FIXED_WINDOW, null, 2, 1, 1.0, 0, null, "org:acme"));
        assertTrue(backend.check("ann", 1, limits, CombinationLogic.ALL_MUST_PASS).overall().allowed());
        assertTrue(backend.check("bob", 1, limits, CombinationLogic.ALL_MUST_PASS).overall().allowed());
        assertFalse(backend.check("cat", 1, limits, CombinationLogic.ALL_MUST_PASS).overall().allowed());

        RateLimitConfig standard = new RateLimitConfig(4, 1, 60_000, RateLimitAlgorithm.COMPOSITE);
        assertTrue(backend.getRateLimiter("dan", standard).tryConsume(2));
        assertFalse(backend.getRateLimiter("dan", standard).tryConsume(1));

        assertTrue(backend.remove("ann"));
        assertTrue(backend.getActiveCount() > 0);
        backend.clear();
        assertEquals(0, backend.getActiveCount());
    }

    @Test
    void storesSettingsAndStatistics() {
        store.put("a", "field", "1");
        store.increment(List.of(new SharedStore.Increment("b", Map.of("field", 2L), Duration.ofMinutes(1)),
            new SharedStore.Increment("c", Map.of("field", 3L), Duration.ofMinutes(1))));
        assertEquals(List.of(Map.of("field", "1"), Map.of("field", "2"), Map.of("field", "3")),
            store.entries(List.of("a", "b", "c")));
    }
}
