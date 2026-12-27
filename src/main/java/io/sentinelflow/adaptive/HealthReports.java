package io.sentinelflow.adaptive;

import io.sentinelflow.storage.SavedMap;
import io.sentinelflow.storage.SharedStore;
import io.sentinelflow.util.WildcardPatternMatcher;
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

    /** The worst values any service behind this key reported. */
    SystemHealth healthFor(String key, List<HealthReport> current) {
        List<HealthReport> about = current.stream()
            .filter(report -> WildcardPatternMatcher.matches(key, report.keys())).toList();
        return SystemHealth.builder()
            .cpuUtilization(worst(about, HealthReport::cpuUtilization))
            .errorRate(worst(about, HealthReport::errorRate))
            .responseTimeP95(worst(about, HealthReport::responseTimeP95Ms))
            .build();
    }

    private static double worst(List<HealthReport> reports, Function<HealthReport, Double> value) {
        return reports.stream().map(value).filter(Objects::nonNull).mapToDouble(Double::doubleValue).max()
            .orElse(SystemHealth.UNKNOWN);
    }
}
