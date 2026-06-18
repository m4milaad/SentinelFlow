package io.sentinelflow.loadtest;

import java.time.Instant;
import java.util.List;

/** What a load test did so far, or in the end. */
public record LoadTestState(String id, LoadTestSettings settings, Status status, Instant startedAt, Instant updatedAt,
                            long allowed, long rejected, long failed, String lastError, Latency latency,
                            List<Second> perSecond) {

    public LoadTestState {
        perSecond = List.copyOf(perSecond);
    }

    public enum Status { RUNNING, FINISHED, STOPPED }

    /** Milliseconds, of the answered requests. */
    public record Latency(double average, double p50, double p95, double p99) {}

    public record Second(Instant at, long allowed, long rejected, long failed) {}
}
