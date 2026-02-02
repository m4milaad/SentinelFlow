package io.sentinelflow.ratelimit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What {@link RateLimiter} promises, for every algorithm, with a clock that the test moves. */
class LimiterContractTest {

    private static final long DAY = 86_400_000;
    private static final long START = 20_000 * DAY;

    private final AtomicLong clock = new AtomicLong(START);

    private RateLimiter limiter(RateLimitAlgorithm algorithm, int capacity, int rate, Integer windowSeconds) {
        return InMemoryRateLimiterBackend.createRateLimiter(
            new RateLimitConfig(capacity, rate, 60_000, algorithm, false, windowSeconds), null, clock::get);
    }

    private static int tokens(Random random, int capacity) {
        return switch (random.nextInt(8)) {
            case 0 -> 0;
            case 1 -> capacity + 1;
            default -> 1 + random.nextInt(Math.max(1, capacity));
        };
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void aRefusedCheckChangesNothingAndTheWaitIsExact(RateLimitAlgorithm algorithm) {
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            clock.set(START + random.nextInt(1_000_000));
            RateLimiter limit = limiter(algorithm, 2 + random.nextInt(30), 1 + random.nextInt(13), 1 + random.nextInt(3));
            int capacity = limit.getCapacity();
            for (int step = 0; step < 100; step++) {
                String where = algorithm + " seed " + seed + " step " + step;
                clock.addAndGet(random.nextInt(10) == 0 ? -random.nextInt(2000) : random.nextInt(700));
                int tokens = tokens(random, capacity);
                LimitResult before = limit.check(0, false);
                LimitResult result = limit.check(tokens, true);
                if (result.allowed()) {
                    assertEquals(0, result.retryAfterMs(), where);
                    continue;
                }
                assertEquals(before, limit.check(0, false), where);
                if (tokens == 0) {
                    assertEquals(0, result.retryAfterMs(), where);
                } else if (tokens > capacity) {
                    assertEquals(-1, result.retryAfterMs(), where);
                } else {
                    long wait = result.retryAfterMs();
                    assertTrue(wait > 0, where + " " + result);
                    long now = clock.get();
                    clock.set(now + wait - 1);
                    assertFalse(limit.check(tokens, false).allowed(), where + " passes 1 ms early");
                    clock.set(now + wait);
                    assertTrue(limit.check(tokens, false).allowed(), where + " waiting " + wait + " was not enough");
                    clock.set(now);
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void afterTheResetTimeItIsAsIfNeverUsed(RateLimitAlgorithm algorithm) {
        for (int seed = 0; seed < 100; seed++) {
            Random random = new Random(seed);
            clock.set(START + random.nextInt(1_000_000));
            RateLimiter limit = limiter(algorithm, 2 + random.nextInt(30), 1 + random.nextInt(13), null);
            for (int step = 0; step < 30; step++) {
                clock.addAndGet(random.nextInt(300));
                limit.tryConsume(tokens(random, limit.getCapacity()));
            }
            // The composite reports the reset of the limit that decides, so wait for the longer of its two
            long reset = algorithm == RateLimitAlgorithm.COMPOSITE ? 60_000 : limit.check(0, false).resetAfterMs();
            // A sliding window still counts the token in the last millisecond of its window
            clock.addAndGet(reset + (algorithm == RateLimitAlgorithm.SLIDING_WINDOW ? 1 : 0));
            String where = algorithm + " seed " + seed;
            assertTrue(limit.isUnused(), where);
            assertEquals(0, limit.getUsed(), where);
            assertTrue(limit.tryConsume(limit.getCapacity()), where);
        }
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void aUsedLimiterIsNotUnused(RateLimitAlgorithm algorithm) {
        RateLimiter limit = limiter(algorithm, 10, 1, null);
        assertTrue(limit.isUnused());
        assertTrue(limit.tryConsume(2));
        assertFalse(limit.isUnused());
        assertEquals(2, limit.getUsed());
        // The composite's window is empty again after a second, its bucket is not
        clock.addAndGet(1001);
        assertEquals(algorithm == RateLimitAlgorithm.SLIDING_WINDOW, limit.isUnused());
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void exactlyTheCapacityPasses(RateLimitAlgorithm algorithm) {
        for (int capacity : new int[] {1, 7, Integer.MAX_VALUE}) {
            RateLimiter limit = limiter(algorithm, capacity, 1, null);
            int most = limit.getCapacity();
            assertFalse(limit.tryConsume(0) || limit.tryConsume(-1) || limit.tryConsume(Integer.MIN_VALUE));
            assertEquals(most == Integer.MAX_VALUE, limit.tryConsume(Integer.MAX_VALUE));
            if (most < Integer.MAX_VALUE) {
                assertTrue(limit.tryConsume(most), algorithm + " " + capacity);
            }
            assertFalse(limit.tryConsume(1), algorithm + " " + capacity);
            assertEquals(0, limit.getCurrentTokens());
        }
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void aHugeIdleTimeFillsItAndNoMore(RateLimitAlgorithm algorithm) {
        for (int capacity : new int[] {4, Integer.MAX_VALUE}) {
            clock.set(START);
            RateLimiter limit = limiter(algorithm, capacity, Integer.MAX_VALUE, null);
            int most = limit.getCapacity();
            assertTrue(limit.tryConsume(most));
            clock.addAndGet(100_000 * DAY);
            assertEquals(most, limit.getCurrentTokens());
            assertTrue(limit.tryConsume(most));
            assertFalse(limit.tryConsume(1));
        }
    }

    @ParameterizedTest
    @EnumSource(value = RateLimitAlgorithm.class, names = {"TOKEN_BUCKET", "LEAKY_BUCKET", "COMPOSITE"})
    void withoutARefillRateNothingComesBack(RateLimitAlgorithm algorithm) {
        RateLimiter limit = limiter(algorithm, 4, 0, null);
        assertTrue(limit.tryConsume(limit.getCapacity()));
        assertFalse(limit.tryConsume(limit.getCapacity()));
        clock.addAndGet(1000 * DAY);
        if (algorithm != RateLimitAlgorithm.COMPOSITE) {
            assertEquals(new LimitResult(false, 4, 0, -1, -1), limit.check(1, true));
            assertFalse(limit.isUnused());
        }
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void aClockThatIsSetBackGivesNothingBack(RateLimitAlgorithm algorithm) {
        RateLimiter limit = limiter(algorithm, 4, 1, 60);
        assertTrue(limit.tryConsume(limit.getCapacity()));
        clock.addAndGet(-600_000);
        assertFalse(limit.tryConsume(1));
        clock.set(START);
        assertFalse(limit.tryConsume(1), "what passed while the clock was back came back with it");
    }

    @Test
    void aSlidingWindowIsStillUsedInTheLastMillisecondOfItsWindow() {
        RateLimiter limit = limiter(RateLimitAlgorithm.SLIDING_WINDOW, 2, 1, 60);
        assertTrue(limit.tryConsume(2));
        clock.addAndGet(60_000);
        assertFalse(limit.isUnused());
        clock.addAndGet(1);
        assertTrue(limit.isUnused());
    }

    @ParameterizedTest
    @EnumSource(value = RateLimitAlgorithm.class, names = {"TOKEN_BUCKET", "LEAKY_BUCKET"})
    void aChargeWhileTheClockIsBackDoesNotDateTheBucketBack(RateLimitAlgorithm algorithm) {
        RateLimiter bucket = limiter(algorithm, 4, 1, null);
        assertTrue(bucket.tryConsume(2));
        clock.addAndGet(-600_000);
        assertTrue(bucket.tryConsume(1));
        clock.set(START);
        assertEquals(1, bucket.getCurrentTokens());
    }

    @Test
    void aLookInALaterWindowDoesNotReopenTheEarlierOne() {
        RateLimiter limit = limiter(RateLimitAlgorithm.FIXED_WINDOW, 2, 1, 60);
        assertTrue(limit.tryConsume(2));
        clock.addAndGet(60_000);
        assertEquals(2, limit.getCurrentTokens());
        clock.set(START);
        assertFalse(limit.tryConsume(1));
    }

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void threadsShareOneLimit(RateLimitAlgorithm algorithm) throws InterruptedException {
        RateLimiter limit = limiter(algorithm, 100, 5, null);
        AtomicInteger allowed = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            threads.add(Thread.ofPlatform().start(() -> {
                for (int j = 0; j < 500; j++) {
                    allowed.addAndGet(limit.tryConsume(1) ? 1 : 0);
                }
            }));
        }
        for (Thread thread : threads) {
            thread.join();
        }
        assertEquals(limit.getCapacity(), allowed.get());
    }

    /** The old token bucket gave a full bucket's idle time back after the burst. */
    @Test
    void idlingFullDoesNotPayForARefillAfterTheBurst() {
        RateLimiter bucket = limiter(RateLimitAlgorithm.TOKEN_BUCKET, 10, 10, null);
        clock.addAndGet(5000);
        assertTrue(bucket.tryConsume(10));
        assertFalse(bucket.tryConsume(1), "a second burst passed at once");
    }

    @Test
    void aTokenBucketNeverPassesMoreThanItsCapacityPlusWhatCameBack() {
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            clock.set(random.nextLong(1L << 45));
            int capacity = 1 + random.nextInt(50);
            int rate = 1 + random.nextInt(100);
            RateLimiter bucket = limiter(RateLimitAlgorithm.TOKEN_BUCKET, capacity, rate, null);
            List<long[]> passed = new ArrayList<>();
            for (int step = 0; step < 150; step++) {
                // Now and then long idle, which is where a bucket may remember too much
                long now = clock.addAndGet(random.nextInt(20) == 0 ? random.nextInt(1_000_000) : random.nextInt(100));
                int tokens = 1 + random.nextInt(capacity);
                if (bucket.tryConsume(tokens)) {
                    passed.add(new long[] {now, tokens});
                    long sum = 0;
                    for (int from = passed.size() - 1; from >= 0; from--) {
                        sum += passed.get(from)[1];
                        assertTrue(sum <= capacity + rate * (now - passed.get(from)[0]) / 1000.0 + 1e-6,
                            "seed " + seed + " step " + step);
                    }
                }
            }
        }
    }
}
