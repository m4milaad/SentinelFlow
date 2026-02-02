package io.sentinelflow.ratelimit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The store of limits, with a clock that the test moves. The scheduled clean-up stays out of the way. */
class LimiterStoreTest {

    private static final long HOUR = 3_600_000;
    private static final long DAY = 24 * HOUR;

    private final AtomicLong clock = new AtomicLong(20_000 * DAY);
    private final List<LimiterStore<LimiterStore.Entry>> stores = new ArrayList<>();

    private final RateLimitConfig hourly = new RateLimitConfig(4, 1, 1000, RateLimitAlgorithm.TOKEN_BUCKET);

    @AfterEach
    void close() {
        stores.forEach(LimiterStore::close);
    }

    private LimiterStore<LimiterStore.Entry> store(int maxKeys) {
        LimiterStore<LimiterStore.Entry> store = new LimiterStore<>("test-cleanup", HOUR, clock::get, maxKeys,
            (key, config, old) -> new LimiterStore.Entry(InMemoryRateLimiterBackend.createRateLimiter(config,
                old != null ? old.rateLimiter : null, clock::get), config),
            LoggerFactory.getLogger(LimiterStoreTest.class));
        stores.add(store);
        return store;
    }

    @Test
    void forgetsOnlyWhatIsIdleAndUnusedAgain() {
        LimiterStore<LimiterStore.Entry> store = store(100);
        store.get("untouched", hourly);
        assertTrue(store.get("used", hourly).rateLimiter.tryConsume(4));
        clock.addAndGet(1001);
        store.cleanUp();
        assertNull(store.find("untouched"));
        assertNotNull(store.find("used"));
        clock.addAndGet(4000);
        store.cleanUp();
        assertNull(store.find("used"));
    }

    @Test
    void aGroupIsKeptWhileAnyOfItsLimitsIsUsed() {
        LimiterStore<LimiterStore.Entry> store = store(100);
        RateLimitConfig composite = new RateLimitConfig(10, 1, 100, RateLimitAlgorithm.COMPOSITE);
        assertTrue(store.get("group", composite).rateLimiter.tryConsume(5));
        clock.addAndGet(1500); // its window is empty again, its bucket is not
        store.cleanUp();
        assertNotNull(store.find("group"));
    }

    @Test
    void aLimitThatNeverComesBackIsNeverForgotten() {
        LimiterStore<LimiterStore.Entry> store = store(100);
        RateLimitConfig never = new RateLimitConfig(1, 0, 1000, RateLimitAlgorithm.LEAKY_BUCKET);
        assertTrue(store.get("key", never).rateLimiter.tryConsume(1));
        clock.addAndGet(1000 * DAY);
        store.cleanUp();
        assertNotNull(store.find("key"));
    }

    @Test
    void anEntryWithoutALimiterLeavesWhenIdle() {
        LimiterStore<LimiterStore.Entry> store = new LimiterStore<>("test-cleanup", HOUR, clock::get, 100,
            (key, config, old) -> new LimiterStore.Entry(null, config), LoggerFactory.getLogger(LimiterStoreTest.class));
        stores.add(store);
        store.get("key", hourly);
        clock.addAndGet(1000);
        store.cleanUp();
        assertNotNull(store.find("key"));
        clock.addAndGet(1);
        store.cleanUp();
        assertNull(store.find("key"));
    }

    @Test
    void aChangedLimitKeepsWhatWasUsed() {
        LimiterStore<LimiterStore.Entry> store = store(100);
        RateLimiter first = store.get("key", hourly).rateLimiter;
        assertTrue(first.tryConsume(3));
        assertSame(first, store.get("key", hourly).rateLimiter);
        RateLimiter second = store.get("key", hourly.withLimits(10, 1)).rateLimiter;
        assertNotSame(first, second);
        assertEquals(7, second.getCurrentTokens());
        assertEquals(0, store.get("key", hourly.withLimits(2, 1)).rateLimiter.getCurrentTokens());
    }

    @Test
    void aCleanUpCannotTakeAnEntryThatWasJustHandedOut() {
        LimiterStore<LimiterStore.Entry> store = store(100);
        RateLimiter limiter = store.get("key", hourly).rateLimiter;
        clock.addAndGet(400);
        assertSame(limiter, store.get("key", hourly).rateLimiter);
        clock.addAndGet(900); // idle for longer than the interval only if the look above was not remembered
        store.cleanUp();
        assertNotNull(store.find("key"));
        clock.addAndGet(700);
        LimiterStore.Entry stale = store.get("key", hourly);
        store.cleanUp();
        assertSame(stale, store.find("key"));
    }

    @Test
    void aCallerWaitsForACleanUpThatIsDecidingAboutItsKey() throws InterruptedException {
        CountDownLatch deciding = new CountDownLatch(1);
        CountDownLatch mayDecide = new CountDownLatch(1);
        RateLimiter slow = new TokenBucket(1, 1, clock::get) {
            @Override
            public boolean isUnused() {
                deciding.countDown();
                try {
                    mayDecide.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return true;
            }
        };
        LimiterStore<LimiterStore.Entry> store = new LimiterStore<>("test-cleanup", HOUR, clock::get, 100,
            (key, config, old) -> new LimiterStore.Entry(old == null && deciding.getCount() == 1 ? slow
                : new TokenBucket(1, 1, clock::get), config), LoggerFactory.getLogger(LimiterStoreTest.class));
        stores.add(store);
        store.get("key", hourly);
        clock.addAndGet(2000);

        Thread cleaner = Thread.ofPlatform().start(store::cleanUp);
        assertTrue(deciding.await(5, TimeUnit.SECONDS));
        AtomicReference<LimiterStore.Entry> handedOut = new AtomicReference<>();
        Thread caller = Thread.ofPlatform().start(() -> handedOut.set(store.get("key", hourly)));
        caller.join(300); // it has to wait
        mayDecide.countDown();
        cleaner.join();
        caller.join();
        assertSame(handedOut.get(), store.find("key"), "the caller charges an entry that is gone");
    }

    @Test
    void aFullStoreForgetsTheUnusedFirstHoweverRecent() {
        LimiterStore<LimiterStore.Entry> store = store(100);
        for (int i = 0; i < 50; i++) {
            assertTrue(store.get("used " + i, hourly).rateLimiter.tryConsume(4));
        }
        for (int i = 0; i < 50; i++) {
            store.get("unused " + i, hourly);
        }
        await().atMost(5, TimeUnit.SECONDS).until(() -> store.size() == 50);
        assertTrue(store.keys().stream().allMatch(key -> key.startsWith("used")));
    }

    @Test
    void aStoreFullOfUsedLimitsForgetsTheLongestUnused() {
        LimiterStore<LimiterStore.Entry> store = store(100);
        for (int i = 0; i < 100; i++) {
            clock.incrementAndGet();
            assertTrue(store.get("key " + i, hourly).rateLimiter.tryConsume(4));
        }
        await().atMost(5, TimeUnit.SECONDS).until(() -> store.size() == 90);
        assertNull(store.find("key 9"));
        assertNotNull(store.find("key 10"));
        // Not again within the same second
        for (int i = 100; i < 120; i++) {
            assertTrue(store.get("key " + i, hourly).rateLimiter.tryConsume(4));
        }
        assertEquals(110, store.size());
    }

    @Test
    void aClosedStoreStillAnswersAndStopsItsThread() {
        LimiterStore<LimiterStore.Entry> store = new LimiterStore<>("closing-cleanup", HOUR, clock::get, 2,
            (key, config, old) -> new LimiterStore.Entry(null, config), LoggerFactory.getLogger(LimiterStoreTest.class));
        store.close();
        for (int i = 0; i < 5; i++) {
            store.get("key " + i, hourly);
        }
        assertEquals(5, store.size());
        assertFalse(Thread.getAllStackTraces().keySet().stream()
            .anyMatch(thread -> thread.getName().equals("closing-cleanup") && thread.isAlive()));
    }
}
