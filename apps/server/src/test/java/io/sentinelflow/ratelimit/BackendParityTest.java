package io.sentinelflow.ratelimit;

import io.sentinelflow.TestcontainersConfiguration;
import io.sentinelflow.ratelimit.CompositeRateLimitConfig.LimitDefinition;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Redis and the local backend must give equal answers to equal requests at equal times. */
@SpringBootTest(properties = "ratelimiter.redis.enabled=true")
@Import(TestcontainersConfiguration.class)
class BackendParityTest {

    private static final int STEPS = 250;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private final AtomicLong clock = new AtomicLong(1_800_000_000_000L);

    /** Runs the scripts at the test's time, and keeps their counters for the whole test. */
    private final class ClockedTemplate extends RedisTemplate<String, Object> {

        ClockedTemplate() {
            setConnectionFactory(redisTemplate.getConnectionFactory());
            setKeySerializer(redisTemplate.getKeySerializer());
            setValueSerializer(redisTemplate.getValueSerializer());
            afterPropertiesSet();
        }

        @Override
        public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
            String text = script.getScriptAsString();
            String atTestTime = text.replace("redis.call('TIME')", "{ARGV[#ARGV - 1], ARGV[#ARGV]}");
            assertNotEquals(text, atTestTime);
            // Redis forgets windows by its own clock
            String kept = atTestTime.replace("redis.call('PEXPIRE', limit.key,",
                "redis.call('PEXPIRE', limit.key, 600000) --");
            assertNotEquals(atTestTime, kept);
            Object[] withTime = Arrays.copyOf(args, args.length + 2);
            withTime[args.length] = clock.get() / 1000;
            withTime[args.length + 1] = clock.get() % 1000 * 1000;
            return super.execute(new DefaultRedisScript<>(kept, script.getResultType()), keys, withTime);
        }
    }

    private void advance(Random random) {
        clock.addAndGet(switch (random.nextInt(12)) {
            case 0 -> -random.nextInt(3000);
            case 1 -> 10_000 + random.nextInt(100_000);
            case 2, 3, 4, 5 -> 0;
            default -> random.nextInt(600);
        });
    }

    private static int tokens(Random random, int capacity) {
        return switch (random.nextInt(10)) {
            case 0 -> -random.nextInt(2);
            case 1 -> capacity + 1;
            case 2, 3, 4 -> 1 + random.nextInt(capacity);
            default -> 1;
        };
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void oneLimit(RateLimitAlgorithm algorithm) {
        RateLimiterBackend redis = new RedisRateLimiterBackend(new ClockedTemplate());
        InMemoryRateLimiterBackend local = new InMemoryRateLimiterBackend(60_000, clock::get);
        try {
            for (int seed = 0; seed < 4; seed++) {
                Random random = new Random(seed);
                String key = "parity-" + UUID.randomUUID();
                int capacity = 1 + random.nextInt(20);
                RateLimitConfig config = new RateLimitConfig(capacity, 1 + random.nextInt(7), 60_000, algorithm, false,
                    seed == 0 ? null : 1 + random.nextInt(90));
                for (int step = 0; step < STEPS; step++) {
                    advance(random);
                    int tokens = tokens(random, capacity);
                    boolean charge = random.nextInt(4) != 0;
                    String where = algorithm + " seed " + seed + " step " + step + " tokens " + tokens + " charge " + charge;
                    LimitResult expected = local.getRateLimiter(key, config).check(tokens, charge);
                    assertEquals(expected, redis.getRateLimiter(key, config).check(tokens, charge), where);
                    if (expected.retryAfterMs() > 0) {
                        // The announced wait is the very millisecond from which it passes, in Redis too
                        long now = clock.get();
                        for (long early = 1; early >= 0; early--) {
                            clock.set(now + expected.retryAfterMs() - early);
                            LimitResult later = redis.getRateLimiter(key, config).check(tokens, false);
                            assertEquals(early == 0, later.allowed(), where + " waited " + (expected.retryAfterMs() - early));
                            assertEquals(local.getRateLimiter(key, config).check(tokens, false), later, where);
                        }
                        clock.set(now);
                    }
                }
            }
        } finally {
            local.shutdown();
        }
    }

    @ParameterizedTest
    @EnumSource(CombinationLogic.class)
    void aGroup(CombinationLogic logic) {
        RateLimiterBackend redis = new RedisRateLimiterBackend(new ClockedTemplate());
        InMemoryRateLimiterBackend local = new InMemoryRateLimiterBackend(60_000, clock::get);
        RateLimitAlgorithm[] algorithms = {RateLimitAlgorithm.TOKEN_BUCKET, RateLimitAlgorithm.SLIDING_WINDOW,
            RateLimitAlgorithm.FIXED_WINDOW, RateLimitAlgorithm.LEAKY_BUCKET};
        try {
            for (int seed = 0; seed < 4; seed++) {
                Random random = new Random(seed);
                String key = "parity-" + UUID.randomUUID();
                List<LimitDefinition> limits = new ArrayList<>();
                for (int i = 0; i < 2 + random.nextInt(3); i++) {
                    limits.add(new LimitDefinition("limit" + i, algorithms[(seed + i) % algorithms.length], null,
                        1 + random.nextInt(15), 1 + random.nextInt(5), 1 + random.nextInt(4), 0, null, null,
                        1 + random.nextInt(60)));
                }
                for (int step = 0; step < STEPS; step++) {
                    advance(random);
                    int tokens = tokens(random, 8);
                    assertEquals(local.check(key, tokens, limits, logic), redis.check(key, tokens, limits, logic),
                        logic + " seed " + seed + " step " + step + " tokens " + tokens);
                }
            }
        } finally {
            local.shutdown();
        }
    }
}
