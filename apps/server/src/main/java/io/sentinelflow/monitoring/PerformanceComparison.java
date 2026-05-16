package io.sentinelflow.monitoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A run next to the one before it.
 *
 * @param previousBaseline  null for the first run of a test
 * @param regressionDetails one sentence for each value that got worse by more than its threshold
 */
public record PerformanceComparison(String testName, boolean hasRegression, Severity regressionSeverity,
                                    List<String> regressionDetails, PerformanceRun currentBaseline,
                                    PerformanceRun previousBaseline, Thresholds thresholds) {

    public enum Severity { NONE, MINOR, MODERATE, MAJOR, CRITICAL }

    /** By how many percent a value may get worse. */
    public record Thresholds(double responseTimeThreshold, double throughputThreshold, double successRateThreshold) {}

    public PerformanceComparison {
        regressionDetails = List.copyOf(regressionDetails);
    }

    static PerformanceComparison of(PerformanceRun now, PerformanceRun before, Thresholds allowed) {
        if (before == null) {
            return new PerformanceComparison(now.testName(), false, Severity.NONE,
                List.of("This is the first run of this test"), now, null, allowed);
        }
        List<String> details = new ArrayList<>();
        double worst = Math.max(
            judge("Response time", "ms", before.averageResponseTime(), now.averageResponseTime(), 1,
                allowed.responseTimeThreshold(), details),
            Math.max(
                judge("Throughput", "requests per second", before.throughputPerSecond(), now.throughputPerSecond(), -1,
                    allowed.throughputThreshold(), details),
                judge("Success rate", "%", before.successRate(), now.successRate(), -1,
                    allowed.successRateThreshold(), details)));
        return new PerformanceComparison(now.testName(), !details.isEmpty(), severity(worst), details, now, before, allowed);
    }

    /**
     * @param worse 1 if a higher value is worse, -1 if a lower one is
     * @return how many times the threshold it got worse, 0 if it stayed within
     */
    private static double judge(String name, String unit, double before, double now, int worse, double threshold,
                                List<String> details) {
        double percent = before == 0 ? 0 : (now - before) / before * 100;
        if (percent * worse <= threshold) {
            return 0;
        }
        details.add(String.format(Locale.ROOT, "%s changed by %+.1f%%, from %.2f to %.2f %s", name, percent, before, now, unit));
        return percent * worse / threshold;
    }

    private static Severity severity(double timesThreshold) {
        if (timesThreshold == 0) {
            return Severity.NONE;
        }
        return timesThreshold < 1.5 ? Severity.MINOR : timesThreshold < 2 ? Severity.MODERATE
            : timesThreshold < 3 ? Severity.MAJOR : Severity.CRITICAL;
    }
}
