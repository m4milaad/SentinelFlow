package io.sentinelflow.loadtest;

import io.sentinelflow.loadtest.LoadTestState.Latency;
import io.sentinelflow.loadtest.LoadTestState.Second;
import io.sentinelflow.loadtest.LoadTestState.Status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;

/** The numbers of one running load test. */
class LoadTestRun {

    private static final int SLOTS_PER_MS = 10;
    private static final int LATENCY_SLOTS = 30_000 * SLOTS_PER_MS;

    final String id = UUID.randomUUID().toString();
    final LoadTestSettings settings;
    final Instant startedAt = Instant.now();
    volatile boolean stopped;

    private final long startNanos = System.nanoTime();
    private final AtomicLongArray allowed;
    private final AtomicLongArray rejected;
    private final AtomicLongArray failed;
    private final AtomicLongArray latencies = new AtomicLongArray(LATENCY_SLOTS + 1);
    private final LongAdder latencyNanos = new LongAdder();
    private volatile String lastError;

    LoadTestRun(LoadTestSettings settings) {
        this.settings = settings;
        // Answers to the last requests may take until their timeout
        int seconds = settings.seconds() + settings.timeoutMs() / 1000 + 2;
        this.allowed = new AtomicLongArray(seconds);
        this.rejected = new AtomicLongArray(seconds);
        this.failed = new AtomicLongArray(seconds);
    }

    double elapsedSeconds() {
        return (System.nanoTime() - startNanos) / 1e9;
    }

    void answered(boolean isAllowed, long nanos) {
        (isAllowed ? allowed : rejected).incrementAndGet(second());
        latencies.incrementAndGet((int) Math.min(LATENCY_SLOTS, nanos * SLOTS_PER_MS / 1_000_000));
        latencyNanos.add(nanos);
    }

    void failed(String error) {
        failed.incrementAndGet(second());
        lastError = error;
    }

    private int second() {
        return Math.min(allowed.length() - 1, (int) elapsedSeconds());
    }

    LoadTestState state(Status status) {
        List<Second> seconds = new ArrayList<>();
        long allAllowed = 0;
        long allRejected = 0;
        long allFailed = 0;
        for (int i = 0; i <= second(); i++) {
            seconds.add(new Second(startedAt.plusSeconds(i), allowed.get(i), rejected.get(i), failed.get(i)));
            allAllowed += allowed.get(i);
            allRejected += rejected.get(i);
            allFailed += failed.get(i);
        }
        long answered = allAllowed + allRejected;
        Latency latency = answered == 0 ? null : new Latency(latencyNanos.sum() / 1e6 / answered,
            percentile(0.5, answered), percentile(0.95, answered), percentile(0.99, answered));
        return new LoadTestState(id, settings, status, startedAt, Instant.now(), allAllowed, allRejected, allFailed,
            lastError, latency, seconds);
    }

    private double percentile(double share, long answered) {
        long rank = (long) Math.ceil(share * answered);
        long seen = 0;
        for (int slot = 0; slot <= LATENCY_SLOTS; slot++) {
            seen += latencies.get(slot);
            if (seen >= rank) {
                return (slot + 1.0) / SLOTS_PER_MS;
            }
        }
        return LATENCY_SLOTS / (double) SLOTS_PER_MS;
    }
}
