package io.sentinelflow.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.dao.DataAccessException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class RedisConnectionFailureTest {

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    private SentinelFlowService sentinelFlowService;
    private RateLimiterBackend redisBackend;
    private RateLimiterBackend fallbackBackend;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        
        // Create backends
        redisBackend = new RedisRateLimiterBackend(redisTemplate);
        fallbackBackend = new InMemoryRateLimiterBackend();
        
        // Create service with mocked Redis
        ConfigurationResolver resolver = new ConfigurationResolver(new RateLimiterConfiguration());
        sentinelFlowService = new SentinelFlowService(resolver, redisBackend, fallbackBackend);
    }

    @Test
    void testRedisConnectionFailureDetection() {
        // Mock Redis ping to throw exception
        when(redisTemplate.execute(ArgumentMatchers.<org.springframework.data.redis.core.RedisCallback<Object>>any()))
            .thenThrow(new DataAccessException("Connection failed") {});
        
        assertFalse(redisBackend.isAvailable());
    }

    @Test
    void testFallbackToInMemoryWhenRedisUnavailable() {
        // Mock Redis operations to fail
        when(redisTemplate.execute(ArgumentMatchers.<org.springframework.data.redis.core.RedisCallback<Object>>any()))
            .thenThrow(new DataAccessException("Connection failed") {});
        when(redisTemplate.execute(
            ArgumentMatchers.<org.springframework.data.redis.core.script.RedisScript<Object>>any(),
            ArgumentMatchers.<String>anyList(),
            ArgumentMatchers.<Object[]>any()))
            .thenThrow(new DataAccessException("Connection failed") {});
        
        String key = "test:fallback";
        
        // Service should fallback to in-memory and still work
        assertTrue(sentinelFlowService.isAllowed(key, 5));
        assertTrue(sentinelFlowService.isAllowed(key, 5));
        assertFalse(sentinelFlowService.isAllowed(key, 1));
        assertSame(fallbackBackend, sentinelFlowService.withBackend(backend -> backend));
    }

    @Test
    void testRedisTokenBucketExceptionHandling() {
        // Test that the Redis limiter properly handles exceptions
        // This is a more focused test than trying to mock all Redis interactions
        
        // Create a Redis limiter with a null template to force exceptions
        RedisRateLimiter redisTokenBucket = new RedisRateLimiter(null,
            new RedisLimit("test:key", RateLimitAlgorithm.TOKEN_BUCKET, 10, 2, 1));
        
        // Should handle null RedisTemplate gracefully
        assertThrows(RuntimeException.class, () -> redisTokenBucket.tryConsume(5));
        assertThrows(RuntimeException.class, () -> redisTokenBucket.getCurrentTokens());
    }

    @Test
    void testInMemoryBackendAlwaysAvailable() {
        InMemoryRateLimiterBackend inMemoryBackend = new InMemoryRateLimiterBackend();
        assertTrue(inMemoryBackend.isAvailable());
        
        // Should work normally
        RateLimitConfig config = new RateLimitConfig(10, 2);
        RateLimiter limiter = inMemoryBackend.getRateLimiter("test:key", config);
        assertTrue(limiter.tryConsume(5));
        assertEquals(5, limiter.getCurrentTokens());
    }

    @Test
    void testFallbackBehaviorWithMultipleKeys() {
        // Mock Redis to fail
        when(redisTemplate.execute(ArgumentMatchers.<org.springframework.data.redis.core.RedisCallback<Object>>any()))
            .thenThrow(new DataAccessException("Connection failed") {});
        
        String key1 = "test:key1";
        String key2 = "test:key2";
        
        // Each key should have independent limits in fallback mode
        assertTrue(sentinelFlowService.isAllowed(key1, 10));
        assertTrue(sentinelFlowService.isAllowed(key2, 10));
        
        assertFalse(sentinelFlowService.isAllowed(key1, 1));
        assertFalse(sentinelFlowService.isAllowed(key2, 1));
    }

    @Test
    void testFallbackWhenPrimaryThrowsDuringConsume() {
        RateLimiterBackend primaryBackend = mock(RateLimiterBackend.class);
        RateLimiterBackend replacement = mock(RateLimiterBackend.class);
        RateLimiter failingLimiter = mock(RateLimiter.class);
        RateLimiter fallbackLimiter = mock(RateLimiter.class);
        RateLimitConfig config = new RateLimitConfig(10, 2);
        when(primaryBackend.getRateLimiter("key", config)).thenReturn(failingLimiter);
        when(failingLimiter.check(1, true)).thenThrow(new RuntimeException("Primary backend failure"));
        when(replacement.getRateLimiter("key", config)).thenReturn(fallbackLimiter);
        when(fallbackLimiter.check(1, true)).thenReturn(new LimitResult(true, 10, 9, 0, 500));

        assertTrue(service(primaryBackend, replacement).check("key", 1, config).allowed());

        verify(failingLimiter).check(1, true);
        verify(fallbackLimiter).check(1, true);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aFailingReplacementRefuses(boolean atTheLimiter) {
        RateLimiterBackend primaryBackend = mock(RateLimiterBackend.class);
        RateLimiterBackend replacement = mock(RateLimiterBackend.class);
        RateLimiter fallbackLimiter = mock(RateLimiter.class);
        RateLimitConfig config = new RateLimitConfig(10, 2);
        when(primaryBackend.getRateLimiter("key", config)).thenThrow(new RuntimeException("Primary backend failure"));
        if (atTheLimiter) {
            when(replacement.getRateLimiter("key", config)).thenReturn(fallbackLimiter);
            when(fallbackLimiter.check(1, true)).thenThrow(new RuntimeException("Fallback failure"));
        } else {
            when(replacement.getRateLimiter("key", config)).thenThrow(new RuntimeException("Fallback failure"));
        }

        assertEquals(LimitResult.refused(10, SentinelFlowService.RETRY_MS),
            service(primaryBackend, replacement).check("key", 1, config));
        verify(replacement).getRateLimiter("key", config);
    }

    // The clock starts below zero, as System.nanoTime may
    private final AtomicLong now = new AtomicLong(-TimeUnit.HOURS.toNanos(1));
    private final AtomicInteger redisCalls = new AtomicInteger();
    private volatile boolean redisDown;
    private final RateLimiterBackend redis = mock(RateLimiterBackend.class);

    private SentinelFlowService service(RateLimiterBackend primaryBackend, RateLimiterBackend replacement) {
        return new SentinelFlowService(new ConfigurationResolver(new RateLimiterConfiguration()),
            primaryBackend, replacement, now::get);
    }

    private void wait(int milliseconds) {
        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(milliseconds));
    }

    /** Says who answered, and fails like Redis does when it is down. */
    private String ask(SentinelFlowService service) {
        return service.withBackend(backend -> {
            if (backend != redis) {
                return "replacement";
            }
            redisCalls.incrementAndGet();
            if (redisDown) {
                wait(2000); // the connect timeout
                throw new RedisConnectionFailureException("down");
            }
            return "redis";
        });
    }

    static Stream<RateLimiterBackend> replacements() {
        return Stream.of(new InMemoryRateLimiterBackend(), new SameAnswerBackend(true), new SameAnswerBackend(false));
    }

    @ParameterizedTest
    @MethodSource("replacements")
    void afterAFailureRedisIsLeftAloneForFiveSecondsAndThenUsedAgain(RateLimiterBackend replacement) {
        SentinelFlowService service = service(redis, replacement);
        assertEquals("redis", ask(service));

        redisDown = true;
        assertEquals("replacement", ask(service));
        redisDown = false;
        wait(4999);
        assertEquals("replacement", ask(service));
        assertEquals(2, redisCalls.get());

        wait(1);
        assertEquals("redis", ask(service));
        assertEquals("redis", ask(service));
        assertEquals(4, redisCalls.get());
    }

    @Test
    void aFailedProbeStartsTheWaitAgain() {
        SentinelFlowService service = service(redis, fallbackBackend);
        redisDown = true;
        ask(service);

        wait(7000);
        assertEquals("replacement", ask(service));
        wait(4999);
        ask(service);
        assertEquals(2, redisCalls.get());

        redisDown = false;
        wait(1);
        assertEquals("redis", ask(service));
    }

    @Test
    void aLateSuccessFromBeforeTheFailureDoesNotEndTheOutage() {
        SentinelFlowService service = service(redis, fallbackBackend);

        service.withBackend(backend -> {
            redisDown = true;
            ask(service); // another request fails while this one is still under way
            redisDown = false;
            return "answered late";
        });

        assertEquals("replacement", ask(service));
    }

    @Test
    void ofManyRequestsAtOnceOneTriesRedisAgain() throws Exception {
        SentinelFlowService service = service(redis, fallbackBackend);
        redisDown = true;
        ask(service);
        wait(5000);

        int requests = 50;
        CountDownLatch othersAnswered = new CountDownLatch(requests - 1);
        AtomicInteger probes = new AtomicInteger();
        try (ExecutorService threads = Executors.newFixedThreadPool(requests)) {
            List<Future<Boolean>> answers = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                answers.add(threads.submit(() -> service.withBackend(backend -> {
                    if (backend != redis) {
                        othersAnswered.countDown();
                        return true;
                    }
                    probes.incrementAndGet();
                    // The probe is still under way while all the others are answered
                    return await(othersAnswered);
                })));
            }
            for (Future<Boolean> answer : answers) {
                assertTrue(answer.get());
            }
        }
        assertEquals(1, probes.get());
    }

    @Test
    void manyFailuresAtOnceAreReportedOnce(CapturedOutput output) throws Exception {
        SentinelFlowService service = service(redis, fallbackBackend);
        int requests = 20;
        CountDownLatch allAtRedis = new CountDownLatch(requests);
        try (ExecutorService threads = Executors.newFixedThreadPool(requests)) {
            List<Future<Boolean>> answers = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                answers.add(threads.submit(() -> service.withBackend(backend -> {
                    if (backend != redis) {
                        return true;
                    }
                    allAtRedis.countDown();
                    await(allAtRedis);
                    throw new RedisConnectionFailureException("down");
                })));
            }
            for (Future<Boolean> answer : answers) {
                assertTrue(answer.get());
            }
        }
        assertEquals(1, output.getAll().split("Redis failed, using", -1).length - 1);
    }

    private static boolean await(CountDownLatch latch) {
        try {
            return latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void testRedisBackendHandlesExceptionsGracefully() {
        // Mock Redis operations to throw exceptions
        when(redisTemplate.scan(any())).thenThrow(new DataAccessException("Connection error") {});
        when(redisTemplate.delete(ArgumentMatchers.<String>anyCollection()))
            .thenThrow(new DataAccessException("Connection error") {});
        
        // Should not throw exceptions
        assertDoesNotThrow(() -> redisBackend.clear());
        assertEquals(0, redisBackend.getActiveCount());
    }
}
