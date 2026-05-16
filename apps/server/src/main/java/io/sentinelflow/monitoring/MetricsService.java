package io.sentinelflow.monitoring;

import io.sentinelflow.ratelimit.LimitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Counts the checks of this instance, and knows whether it reaches Redis. */
@Service
public class MetricsService {

    private static final Logger logger = LoggerFactory.getLogger(MetricsService.class);
    private static final long FORGET_KEYS_AFTER_MS = 3_600_000;

    private static final class Counts {
        private final LongAdder allowed = new LongAdder();
        private final LongAdder denied = new LongAdder();
        private final LongAdder wouldBlock = new LongAdder();
        private volatile long lastUsed;

        void add(LimitResult result) {
            (result.allowed() ? allowed : denied).increment();
            if (result.wouldBlock()) {
                wouldBlock.increment();
            }
        }
    }

    private final Map<String, Counts> keys = new ConcurrentHashMap<>();
    // Not the sum of the keys, because those are forgotten
    private final Counts total = new Counts();
    private RedisConnectionFactory redis;
    private volatile boolean redisConnected;

    @Autowired(required = false)
    void setRedis(RedisConnectionFactory redis) {
        this.redis = redis;
    }

    public void count(String key, LimitResult result) {
        Counts counts = keys.computeIfAbsent(key, k -> new Counts());
        counts.lastUsed = System.currentTimeMillis();
        counts.add(result);
        total.add(result);
    }

    @Scheduled(fixedDelay = 30_000)
    void checkRedis() {
        if (redis == null) {
            return;
        }
        boolean connected;
        try (RedisConnection connection = redis.getConnection()) {
            connection.ping();
            connected = true;
        } catch (RuntimeException e) {
            connected = false;
            if (redisConnected) {
                logger.error("Lost the connection to Redis: {}", e.getMessage());
            }
        }
        if (connected && !redisConnected) {
            logger.info("Connected to Redis");
        }
        redisConnected = connected;
    }

    @Scheduled(fixedDelay = 60_000)
    void forgetIdleKeys() {
        forgetKeysNotUsedSince(System.currentTimeMillis() - FORGET_KEYS_AFTER_MS);
    }

    void forgetKeysNotUsedSince(long time) {
        keys.values().removeIf(counts -> counts.lastUsed < time);
    }

    public boolean isRedisConnected() {
        return redisConnected;
    }

    public long getTotalAllowedRequests() {
        return total.allowed.sum();
    }

    public long getTotalDeniedRequests() {
        return total.denied.sum();
    }

    public long getTotalWouldBlockRequests() {
        return total.wouldBlock.sum();
    }

    public MetricsResponse getMetrics() {
        Map<String, MetricsResponse.KeyMetrics> perKey = new HashMap<>();
        keys.forEach((key, counts) -> perKey.put(key, new MetricsResponse.KeyMetrics(counts.allowed.sum(),
            counts.denied.sum(), counts.lastUsed, counts.wouldBlock.sum())));
        return new MetricsResponse(perKey, redisConnected, getTotalAllowedRequests(), getTotalDeniedRequests(),
            getTotalWouldBlockRequests());
    }
}
