package io.sentinelflow.ratelimit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Both windows with a clock that the test moves. */
class WindowTest {

    private static final long SECOND = 1000;
    private static final long DAY = 86_400 * SECOND;
    private static final long MONTH = 30 * DAY;

    private final AtomicLong clock = new AtomicLong(20_000 * DAY);

    private SlidingWindow sliding(int capacity, long windowMs) {
        return new SlidingWindow(capacity, 1, windowMs, clock::get);
    }

    private FixedWindow fixed(int capacity, long windowMs) {
        return new FixedWindow(capacity, 1, windowMs, clock::get);
    }

    @ParameterizedTest
    @ValueSource(longs = {SECOND, DAY, MONTH})
    void aSlidingWindowNeverExceedsItsLimitAndStaysSmall(long window) {
        int capacity = 200;
        SlidingWindow limit = sliding(capacity, window);
        Deque<long[]> passed = new ArrayDeque<>();
        Random random = new Random(7);
        int allowed = 0;
        for (int i = 0; i < 20_000; i++) {
            long now = clock.addAndGet(random.nextLong(Math.max(2, window / 300)));
            int tokens = 1 + random.nextInt(3);
            if (limit.tryConsume(tokens)) {
                passed.add(new long[] {now, tokens});
                allowed += tokens;
            }
            passed.removeIf(request -> request[0] < now - window);
            assertTrue(passed.stream().mapToLong(request -> request[1]).sum() <= capacity);
        }
        assertTrue(limit.sliceCount() <= SlidingWindow.SLICES + 1, "slices: " + limit.sliceCount());
        long windows = (clock.get() - 20_000 * DAY) / window;
        assertTrue(allowed > 0.9 * capacity * windows, allowed + " in " + windows + " windows");
    }

    @Test
    void aSlidingWindowSaysWhenThereIsRoomAgain() {
        SlidingWindow limit = sliding(10, DAY);
        assertTrue(limit.tryConsume(4));
        clock.addAndGet(DAY / 2);
        assertEquals(new LimitResult(true, 10, 0, 0, DAY), limit.check(6, true));

        LimitResult refused = limit.check(3, true);
        assertFalse(refused.allowed());
        assertEquals(DAY / 2 + 1, refused.retryAfterMs());
        assertEquals(DAY / 2 + 1, limit.check(4, false).retryAfterMs());
        assertEquals(DAY + 1, limit.check(5, false).retryAfterMs());
        assertEquals(-1, limit.check(11, false).retryAfterMs());

        clock.addAndGet(DAY / 2 + 1);
        assertEquals(4, limit.getCurrentTokens());
        assertTrue(limit.tryConsume(3));
    }

    @Test
    void aFixedWindowStartsAgainAtMidnightUtc() {
        FixedWindow limit = fixed(3, DAY);
        clock.addAndGet(DAY - 5 * SECOND);
        assertTrue(limit.tryConsume(3));
        LimitResult refused = limit.check(1, true);
        assertEquals(new LimitResult(false, 3, 0, 5 * SECOND, 5 * SECOND), refused);
        assertEquals(-1, limit.check(4, true).retryAfterMs());

        clock.addAndGet(5 * SECOND);
        assertEquals(3, limit.getCurrentTokens());
        assertEquals(DAY, limit.getWindowTimeRemaining());
    }

    @Test
    void aClockThatIsSetBackGivesNothingBack() {
        SlidingWindow sliding = sliding(2, 60 * SECOND);
        FixedWindow fixed = fixed(2, 60 * SECOND);
        assertTrue(sliding.tryConsume(2) && fixed.tryConsume(2));
        clock.addAndGet(-90 * SECOND);
        assertFalse(sliding.tryConsume(1) || fixed.tryConsume(1));
    }

    @Test
    void nothingIsNotARequest() {
        for (RateLimiter limit : new RateLimiter[] {sliding(5, SECOND), fixed(5, SECOND)}) {
            assertFalse(limit.tryConsume(0) || limit.tryConsume(-1) || limit.tryConsume(6));
            assertEquals(5, limit.getCurrentTokens());
        }
    }

    @Test
    void threadsShareOneLimit() throws InterruptedException {
        for (RateLimiter limit : new RateLimiter[] {sliding(50, DAY), fixed(50, DAY)}) {
            AtomicInteger allowed = new AtomicInteger();
            Thread[] threads = new Thread[8];
            for (int i = 0; i < threads.length; i++) {
                threads[i] = Thread.ofPlatform().start(() -> {
                    for (int j = 0; j < 100; j++) {
                        allowed.addAndGet(limit.tryConsume(1) ? 1 : 0);
                    }
                });
            }
            for (Thread thread : threads) {
                thread.join();
            }
            assertEquals(50, allowed.get());
        }
    }

    @Test
    void withoutASettingTheWindowsAreAsLongAsBefore() {
        assertEquals(1000, new SlidingWindow(1, 1).getWindowSizeMs());
        assertEquals(60_000, new FixedWindow(1, 1).getWindowDurationMs());
        assertEquals(1000, new RateLimitConfig(1, 1, 1, RateLimitAlgorithm.SLIDING_WINDOW, false, 0).windowMs());
    }

    @Test
    void aCounterIsForgottenOnlyWhenItIsFullAgain() throws InterruptedException {
        InMemoryRateLimiterBackend backend = new InMemoryRateLimiterBackend();
        for (RateLimitAlgorithm algorithm : RateLimitAlgorithm.values()) {
            RateLimitConfig config = new RateLimitConfig(4, 1, 0, algorithm, false, 86_400);
            backend.getRateLimiter("unused " + algorithm, config);
            assertTrue(backend.getRateLimiter("used " + algorithm, config).tryConsume(2));
        }
        Thread.sleep(20);
        backend.forceCleanup();
        assertEquals(RateLimitAlgorithm.values().length, backend.getActiveCount());
        backend.shutdown();
    }
}
