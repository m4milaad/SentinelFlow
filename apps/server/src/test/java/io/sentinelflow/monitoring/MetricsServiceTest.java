package io.sentinelflow.monitoring;

import io.sentinelflow.ratelimit.LimitResult;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MetricsServiceTest {

    private static final LimitResult ALLOWED = new LimitResult(true, 10, 9, 0, 0);
    private static final LimitResult REFUSED = new LimitResult(false, 10, 0, 100, 100);
    private static final LimitResult TEST_MODE = new LimitResult(true, 10, 0, 0, 100, true);

    private final MetricsService metrics = new MetricsService();

    @Test
    void countsPerKeyAndInTotal() {
        long start = System.currentTimeMillis();
        metrics.count("a", ALLOWED);
        metrics.count("a", REFUSED);
        metrics.count("a", TEST_MODE);
        metrics.count("b", ALLOWED);

        JsonNode answer = new ObjectMapper().valueToTree(metrics.getMetrics());
        assertEquals(3, answer.get("totalAllowedRequests").asInt());
        assertEquals(1, answer.get("totalDeniedRequests").asInt());
        assertEquals(1, answer.get("totalWouldBlockRequests").asInt());
        assertFalse(answer.get("redisConnected").asBoolean());
        JsonNode a = answer.get("keyMetrics").get("a");
        assertEquals(2, a.get("allowedRequests").asInt());
        assertEquals(1, a.get("deniedRequests").asInt());
        assertEquals(1, a.get("wouldBlockRequests").asInt());
        assertTrue(a.get("lastAccessTime").asLong() >= start);
        assertEquals(1, answer.get("keyMetrics").get("b").get("allowedRequests").asInt());
    }

    @Test
    void forgetsIdleKeysButNotTheTotal() {
        metrics.count("a", ALLOWED);
        metrics.forgetIdleKeys();
        assertEquals(Set.of("a"), metrics.getMetrics().keyMetrics().keySet());
        metrics.forgetKeysNotUsedSince(System.currentTimeMillis() + 1);
        assertEquals(Map.of(), metrics.getMetrics().keyMetrics());
        assertEquals(1, metrics.getTotalAllowedRequests());
    }

    @Test
    void knowsWhetherRedisAnswers() {
        metrics.checkRedis();
        assertFalse(metrics.isRedisConnected(), "Redis is turned off");

        RedisConnectionFactory redis = mock(RedisConnectionFactory.class);
        RedisConnection connection = mock(RedisConnection.class);
        when(redis.getConnection()).thenReturn(connection).thenThrow(new RedisConnectionFailureException("down"))
            .thenReturn(connection);
        metrics.setRedis(redis);
        for (boolean connected : new boolean[] {true, false, true}) {
            metrics.checkRedis();
            assertEquals(connected, metrics.isRedisConnected());
        }
        when(connection.ping()).thenThrow(new IllegalStateException("stopped"));
        metrics.checkRedis();
        assertFalse(metrics.isRedisConnected());
    }
}
