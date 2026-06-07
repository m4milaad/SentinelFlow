package io.sentinelflow.adaptive;

import io.sentinelflow.platform.WildcardPatternMatcher;
import io.sentinelflow.platform.storage.SavedMap;
import io.sentinelflow.platform.storage.SharedStore;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * The latest health reports of the protected services, shared by all instances. SentinelFlow's own load says nothing
 * about them, so without a report nothing is known.
 */
class HealthReports {

    /** A service that stopped reporting may be down or gone, so its last words do not count for long. */
    static final Duration VALID_FOR = Duration.ofMinutes(1);
    private static final int MAX_REPORTS = 1000;

    private final SavedMap<HealthReport> reports;

    HealthReports(SharedStore store, ObjectMapper json) {
        this.reports = new SavedMap<>(store, json, "adaptive:health", HealthReport.class);
    }

    void add(HealthReport report) {
        String name = report.keys() + " " + Objects.requireNonNullElse(report.instance(), "");
        if (reports.values().size() >= MAX_REPORTS && !reports.values().containsKey(name)) {
            throw new IllegalArgumentException("Too many services report their health");
        }
        reports.put(name, new HealthReport(report.keys(), report.instance(), report.cpuUtilization(),
            report.errorRate(), report.responseTimeP95Ms(), Instant.now()));
    }

    /** Fetches what other instances received, and forgets reports that are too old. */
    void reload() {
        reports.reload();
        Instant oldest = Instant.now().minus(VALID_FOR);
        reports.values().forEach((name, report) -> {
            if (report.reportedAt().isBefore(oldest)) {
                reports.remove(name);
            }
        });
    }

    /** The reports that count now, newest first. */
    List<HealthReport> current() {
        Instant oldest = Instant.now().minus(VALID_FOR);
        return reports.values().values().stream()
            .filter(report -> report.reportedAt().isAfter(oldest))
            .sorted(Comparator.comparing(HealthReport::reportedAt).reversed())
            .toList();
    }

    /** What counts for the limits of a key: the worst values of all services behind it. Null: not reported. */
    record Health(Double cpuUtilization, Double errorRate, Double responseTimeP95Ms) {

        enum Level { OVERLOADED, NORMAL, SOME_ROOM, ROOM }

        /** Only reported values can overload a service, and only a service that reports CPU and errors has room. */
        Level level() {
            double cpu = known(cpuUtilization);
            double errors = known(errorRate);
            double slowest = known(responseTimeP95Ms);
            if (cpu > 0.8 || slowest > 2000 || errors > 0.05) {
                return Level.OVERLOADED;
            }
            if (cpu < 0.3 && errors < 0.001 && (responseTimeP95Ms == null || slowest <= 500)) {
                return Level.ROOM;
            }
            return cpu < 0.5 && errors < 0.005 ? Level.SOME_ROOM : Level.NORMAL;
        }

        /** Every comparison with NaN is false. */
        private static double known(Double value) {
            return value == null ? Double.NaN : value;
        }
    }

    static Health healthFor(String key, List<HealthReport> current) {
        List<HealthReport> about = current.stream()
            .filter(report -> WildcardPatternMatcher.matches(key, report.keys())).toList();
        return new Health(worst(about, HealthReport::cpuUtilization), worst(about, HealthReport::errorRate),
            worst(about, HealthReport::responseTimeP95Ms));
    }

    private static Double worst(List<HealthReport> reports, Function<HealthReport, Double> value) {
        return reports.stream().map(value).filter(Objects::nonNull).max(Double::compare).orElse(null);
    }
}
