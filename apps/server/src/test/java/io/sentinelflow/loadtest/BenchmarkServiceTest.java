package io.sentinelflow.loadtest;

import io.sentinelflow.ratelimit.RateLimiterService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Timeout(30)
class BenchmarkServiceTest {

    private final RateLimiterService limiter = mock(RateLimiterService.class);

    private static BenchmarkRequest request(int threads, long requests, int seconds) {
        return new BenchmarkRequest(threads, requests, seconds, 1);
    }

    @Test
    void workersStopWhenTheDurationIsOver() throws InterruptedException {
        AtomicLong clock = new AtomicLong();
        when(limiter.isAllowed(anyString(), anyInt())).thenAnswer(call -> {
            clock.addAndGet(100_000_000); // each request takes a tenth of a second
            return true;
        });
        var service = new BenchmarkService(limiter, clock::get, Duration.ofSeconds(10));

        var response = service.run(request(1, 1_000_000, 2));

        assertEquals(20, response.getTotalRequests());
        assertEquals(2.0, response.getDurationSeconds());
        assertEquals(10.0, response.getThroughputPerSecond());
    }

    @Test
    void aLongDelayDoesNotOutlastTheDuration() throws InterruptedException {
        when(limiter.isAllowed(anyString(), anyInt())).thenReturn(true);
        var request = request(1, 100, 1);
        request.setDelayBetweenRequestsMs(10_000L);

        var response = new BenchmarkService(limiter).run(request);

        assertTrue(response.isSuccess());
        assertTrue(response.getDurationSeconds() < 5, "took " + response.getDurationSeconds());
    }

    @Test
    void refusalsAreNoErrorsButFailuresAre() throws InterruptedException {
        when(limiter.isAllowed("p:0", 1)).thenReturn(true, false, true, false);
        when(limiter.isAllowed("p:1", 1)).thenThrow(new IllegalStateException("Redis is away"));
        var request = request(2, 4, 10);
        request.setKeyPrefix("p");

        var response = new BenchmarkService(limiter).run(request);

        assertEquals(8, response.getTotalRequests());
        assertEquals(2, response.getSuccessfulRequests());
        assertEquals(4, response.getErrorRequests());
        assertEquals(25.0, response.getSuccessRate());
    }

    @Test
    void aMissingPrefixAndDelayMeanTheUsualOnes() throws InterruptedException {
        when(limiter.isAllowed("benchmark:0", 1)).thenReturn(true);
        var request = request(1, 3, 10);
        request.setKeyPrefix(null);
        request.setDelayBetweenRequestsMs(null);

        var response = new BenchmarkService(limiter).run(request);

        assertEquals(3, response.getSuccessfulRequests());
        assertEquals(0, response.getErrorRequests());
    }

    @Test
    void closingTheServiceEndsItsThreads() throws InterruptedException {
        Set<Thread> workers = ConcurrentHashMap.newKeySet();
        when(limiter.isAllowed(anyString(), anyInt())).thenAnswer(call -> workers.add(Thread.currentThread()));

        var service = new BenchmarkService(limiter);
        service.run(request(4, 5, 10));
        service.close();

        assertFalse(workers.isEmpty());
        for (Thread worker : workers) {
            assertTrue(worker.join(Duration.ofSeconds(5)), worker.getName() + " is still running");
        }
    }

    @Test
    void twoRunsAtOnceDoNotWaitForEachOther() throws Exception {
        CyclicBarrier bothInside = new CyclicBarrier(2);
        when(limiter.isAllowed(anyString(), anyInt())).thenAnswer(call -> {
            bothInside.await(10, TimeUnit.SECONDS);
            return true;
        });
        var service = new BenchmarkService(limiter);

        try (ExecutorService callers = Executors.newFixedThreadPool(2)) {
            var runs = callers.invokeAll(List.<Callable<BenchmarkResponse>>of(
                () -> service.run(request(1, 5, 20)), () -> service.run(request(1, 5, 20))));
            for (Future<BenchmarkResponse> run : runs) {
                assertEquals(5, run.get().getSuccessfulRequests());
                assertEquals(0, run.get().getErrorRequests());
            }
        }
    }

    /** A call that never returns by itself. */
    private CountDownLatch hang(CountDownLatch entered) {
        CountDownLatch interrupted = new CountDownLatch(1);
        when(limiter.isAllowed(anyString(), anyInt())).thenAnswer(call -> {
            entered.countDown();
            try {
                new CountDownLatch(1).await();
            } catch (InterruptedException e) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return true;
        });
        return interrupted;
    }

    @Test
    void aRunThatHangsTimesOutAndStopsItsWorkers() throws InterruptedException {
        CountDownLatch interrupted = hang(new CountDownLatch(1));
        var service = new BenchmarkService(limiter, System::nanoTime, Duration.ZERO);

        var response = service.run(request(1, 5, 1));

        assertFalse(response.isSuccess());
        assertEquals("Benchmark timed out", response.getErrorMessage());
        assertTrue(interrupted.await(5, TimeUnit.SECONDS));
    }

    @Test
    void anInterruptedRunStopsItsWorkers() throws InterruptedException {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch interrupted = hang(entered);
        var service = new BenchmarkService(limiter);
        AtomicReference<Exception> failure = new AtomicReference<>();
        Thread caller = Thread.ofPlatform().start(() -> {
            try {
                service.run(request(1, 5, 20));
            } catch (InterruptedException e) {
                failure.set(e);
            }
        });
        assertTrue(entered.await(5, TimeUnit.SECONDS));

        caller.interrupt();

        assertTrue(caller.join(Duration.ofSeconds(5)));
        assertInstanceOf(InterruptedException.class, failure.get());
        assertTrue(interrupted.await(5, TimeUnit.SECONDS));
    }
}
