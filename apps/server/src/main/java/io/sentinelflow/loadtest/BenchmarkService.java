package io.sentinelflow.loadtest;

import io.sentinelflow.ratelimit.RateLimiterService;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.stream.IntStream;

/**
 * Calls the limiter from several threads, without HTTP, and counts what happened. The workers of a run stop when its
 * duration is over, and the threads end with the server.
 */
@Service
public class BenchmarkService {

    private record Tally(long total, long successful, long errors) {}

    private final RateLimiterService rateLimiterService;
    private final LongSupplier nanoTime;
    private final Duration grace;
    private final ExecutorService pool =
        Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("Benchmark-Worker-", 0).factory());

    @Autowired
    public BenchmarkService(RateLimiterService rateLimiterService) {
        this(rateLimiterService, System::nanoTime, Duration.ofSeconds(10));
    }

    /** @param grace how long after the duration a run waits for a call that hangs */
    BenchmarkService(RateLimiterService rateLimiterService, LongSupplier nanoTime, Duration grace) {
        this.rateLimiterService = rateLimiterService;
        this.nanoTime = nanoTime;
        this.grace = grace;
    }

    public BenchmarkResponse run(BenchmarkRequest request) throws InterruptedException {
        long start = nanoTime.getAsLong();
        long durationNanos = TimeUnit.SECONDS.toNanos(request.getDurationSeconds());
        int threads = request.getConcurrentThreads();
        List<Callable<Tally>> workers = IntStream.range(0, threads)
            .<Callable<Tally>>mapToObj(number -> () -> work(request, number, start + durationNanos))
            .toList();

        // Cancels, which interrupts, whatever is not done in time or when this thread is interrupted
        List<Future<Tally>> results = pool.invokeAll(workers, durationNanos + grace.toNanos(), TimeUnit.NANOSECONDS);
        if (results.stream().anyMatch(Future::isCancelled)) {
            return BenchmarkResponse.error("Benchmark timed out");
        }

        Tally sum = results.stream().map(Future::resultNow)
            .reduce(new Tally(0, 0, 0), (a, b) -> new Tally(
                a.total() + b.total(), a.successful() + b.successful(), a.errors() + b.errors()));
        double seconds = (nanoTime.getAsLong() - start) / 1e9;
        return new BenchmarkResponse(sum.total(), sum.successful(), sum.errors(), seconds, sum.total() / seconds,
            sum.total() > 0 ? 100.0 * sum.successful() / sum.total() : 0.0, threads, request.getRequestsPerThread());
    }

    @PreDestroy
    void close() {
        pool.shutdownNow();
    }

    private Tally work(BenchmarkRequest request, int number, long deadline) {
        String prefix = request.getKeyPrefix() != null ? request.getKeyPrefix() : "benchmark";
        String key = prefix + ":" + number;
        long delayNanos = request.getDelayBetweenRequestsMs() != null
            ? TimeUnit.MILLISECONDS.toNanos(request.getDelayBetweenRequestsMs()) : 0;
        long total = 0;
        long successful = 0;
        long errors = 0;

        while (total < request.getRequestsPerThread() && nanoTime.getAsLong() - deadline < 0
                && !Thread.currentThread().isInterrupted()) {
            try {
                // A refused request is not an error
                if (rateLimiterService.isAllowed(key, request.getTokensPerRequest())) {
                    successful++;
                }
            } catch (RuntimeException e) {
                errors++;
            }
            total++;
            if (delayNanos > 0) {
                try {
                    TimeUnit.NANOSECONDS.sleep(Math.min(delayNanos, deadline - nanoTime.getAsLong()));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        return new Tally(total, successful, errors);
    }
}
