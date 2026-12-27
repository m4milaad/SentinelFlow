package io.sentinelflow.ratelimit;

import io.sentinelflow.TestcontainersConfiguration;
import io.sentinelflow.ratelimit.CompositeRateLimitConfig.LimitDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Several limits in one step, against a real Redis. The local backend must give the same answers. */
@SpringBootTest(properties = "ratelimiter.redis.enabled=true")
@Import(TestcontainersConfiguration.class)
class RedisGroupCheckTest {

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private final String key = "group-" + UUID.randomUUID();

    private static LimitDefinition limit(String name, String key, RateLimitAlgorithm algorithm, int capacity) {
        return new LimitDefinition(name, algorithm, null, capacity, 1, 1.0, 0, null, key);
    }

    private List<RateLimiterBackend> backends() {
        return List.of(new RedisRateLimiterBackend(redisTemplate), new InMemoryRateLimiterBackend());
    }

    @ParameterizedTest
    @EnumSource(value = RateLimitAlgorithm.class, names = "COMPOSITE", mode = EnumSource.Mode.EXCLUDE)
    void aRefusedRequestUsesNothingEvenWithManyInstances(RateLimitAlgorithm algorithm) throws Exception {
        List<LimitDefinition> limits = List.of(
            limit("total", null, RateLimitAlgorithm.FIXED_WINDOW, 1_000_000),
            limit("small", null, algorithm, 20));
        try (var executor = Executors.newFixedThreadPool(16)) {
            List<Callable<Boolean>> requests = new ArrayList<>();
            for (int i = 0; i < 400; i++) {
                requests.add(() -> new RedisRateLimiterBackend(redisTemplate)
                    .check(key, 1, limits, CombinationLogic.ALL_MUST_PASS).overall().allowed());
            }
            int allowed = 0;
            for (Future<Boolean> answer : executor.invokeAll(requests)) {
                allowed += answer.get() ? 1 : 0;
            }

            GroupResult.Part total = new RedisRateLimiterBackend(redisTemplate)
                .check(key, 1_000_001, limits, CombinationLogic.ALL_MUST_PASS).parts().getFirst();
            assertEquals(1_000_000 - allowed, total.before());
            assertTrue(allowed >= 20 && allowed < 60, algorithm + " allowed " + allowed);
        }
    }

    @Test
    void requestsOfDifferentKeysCanShareALimit() {
        for (RateLimiterBackend backend : backends()) {
            String company = "org:" + key;
            for (String user : List.of("ann", "bob")) {
                assertTrue(backend.check(user + key, 1, List.of(
                    limit("user", null, RateLimitAlgorithm.FIXED_WINDOW, 5),
                    limit("company", company, RateLimitAlgorithm.FIXED_WINDOW, 2)), CombinationLogic.ALL_MUST_PASS)
                    .overall().allowed());
            }
            GroupResult third = backend.check("cat" + key, 1, List.of(
                limit("user", null, RateLimitAlgorithm.FIXED_WINDOW, 5),
                limit("company", company, RateLimitAlgorithm.FIXED_WINDOW, 2)), CombinationLogic.ALL_MUST_PASS);
            assertFalse(third.overall().allowed());
            assertEquals(5, third.parts().getFirst().after());

            assertTrue(backend.remove(company));
            assertFalse(backend.remove(company));
        }
    }

    @ParameterizedTest
    @EnumSource(CombinationLogic.class)
    void bothBackendsGiveTheSameAnswers(CombinationLogic logic) {
        List<LimitDefinition> limits = List.of(
            new LimitDefinition("a", RateLimitAlgorithm.FIXED_WINDOW, null, 2, 1, 1, 1, null),
            new LimitDefinition("b", RateLimitAlgorithm.FIXED_WINDOW, null, 4, 1, 3, 2, null),
            new LimitDefinition("c", RateLimitAlgorithm.FIXED_WINDOW, null, 6, 1, 2, 3, null));
        List<List<String>> answers = new ArrayList<>();
        for (RateLimiterBackend backend : backends()) {
            List<String> answer = new ArrayList<>();
            for (int i = 0; i < 13; i++) {
                GroupResult result = backend.check(key, 1, limits, logic);
                answer.add(result.overall().allowed() + " " + result.overall().limit() + " " + result.overall().remaining()
                    + " " + result.parts().stream().map(part -> part.before() + ">" + part.after()).toList());
            }
            answers.add(answer);
        }
        assertEquals(answers.get(1), answers.get(0));
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void aRefusedCallerIsToldWhenToComeBack(RateLimitAlgorithm algorithm) throws InterruptedException {
        RateLimiter limiter = new RedisRateLimiterBackend(redisTemplate)
            .getRateLimiter(key, new RateLimitConfig(4, 5, 60_000, algorithm));
        LimitResult first = limiter.check(2, true);
        assertTrue(first.allowed());
        assertEquals(algorithm == RateLimitAlgorithm.COMPOSITE ? 0 : 2, first.remaining());
        limiter.check(2, true);

        LimitResult refused = limiter.check(2, true);
        assertFalse(refused.allowed());
        assertTrue(refused.retryAfterMs() > 0 && refused.retryAfterMs() <= 60_000, refused.toString());
        assertEquals(-1, limiter.check(5, true).retryAfterMs());
        if (algorithm != RateLimitAlgorithm.FIXED_WINDOW) { // opens at the full minute, too long for a test
            Thread.sleep(refused.retryAfterMs() + 5);
            assertTrue(limiter.check(2, true).allowed());
        }
    }
}
