package io.sentinelflow.history;

import java.time.Instant;
import java.util.List;

/**
 * What callers asked for in a period.
 *
 * @param previous totals of the equally long period before, null when it is no longer stored
 */
public record TrafficReport(Instant from, Instant to, Totals totals, Totals previous, List<Point> points,
                            List<AlgorithmTotals> algorithms, List<KeyTotals> keys) {

    public TrafficReport {
        points = List.copyOf(points);
        algorithms = List.copyOf(algorithms);
        keys = List.copyOf(keys);
    }

    public record Totals(long allowed, long rejected) {}

    /** @param seconds how long the point covers */
    public record Point(Instant at, long seconds, long allowed, long rejected) {}

    public record AlgorithmTotals(String algorithm, long allowed, long rejected, double averageMs) {}

    /** @param key null for all keys beyond the ones that are counted on their own */
    public record KeyTotals(String key, String algorithm, long allowed, long rejected) {}
}
