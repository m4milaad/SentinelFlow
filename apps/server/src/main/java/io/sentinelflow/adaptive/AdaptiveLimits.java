package io.sentinelflow.adaptive;

import io.sentinelflow.adaptive.AdaptiveStatus.Limits;
import io.sentinelflow.adaptive.HealthReports.Health;
import io.sentinelflow.platform.storage.SavedMap;
import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.ratelimit.ConfigurationResolver;
import io.sentinelflow.ratelimit.RateLimitConfig;
import jakarta.annotation.PostConstruct;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Raises and lowers limits by fixed rules: down when a service is overloaded or a key gets far more traffic than usual,
 * up when the service says it has room. Limits set by hand come before that, and work even if this is turned off.
 */
@Service
@EnableConfigurationProperties(AdaptiveSettings.class)
public class AdaptiveLimits {

    /** A limit that an operator set for a key. Redis holds it in this form. */
    public record ManualLimit(@Min(value = 1, message = "Capacity must be at least 1") int capacity,
                              @Min(value = 1, message = "Refill rate must be at least 1") int refillRate,
                              @NotBlank(message = "Reason is required") String reason) {}

    /** What a rule does to the configured limit, and how sure it is that this is right. */
    private record Step(double factor, double confidence, String reason) {}

    private record Adjustment(RateLimitConfig from, RateLimitConfig to, Step step, Map<String, String> reasoning,
                              Instant since) {}

    private final AdaptiveSettings settings;
    private final ConfigurationResolver configuration;
    private final TrafficWatch traffic;
    private final HealthReports health;
    private final SavedMap<ManualLimit> manual;
    private volatile Map<String, Adjustment> adjustments = Map.of();
    private Map<String, Health.Level> lastLevels = Map.of();

    public AdaptiveLimits(AdaptiveSettings settings, ConfigurationResolver configuration, TrafficWatch traffic,
                          SharedStore store, ObjectMapper json) {
        this.settings = settings;
        this.configuration = configuration;
        this.traffic = traffic;
        this.health = new HealthReports(store, json);
        this.manual = new SavedMap<>(store, json, "adaptive:overrides", ManualLimit.class);
    }

    public boolean isEnabled() {
        return settings.enabled();
    }

    AdaptiveSettings settings() {
        return settings;
    }

    void reportHealth(HealthReport report) {
        health.add(report);
    }

    List<HealthReport> currentHealth() {
        return health.current();
    }

    /** An overloaded service must not wait for the next regular evaluation. */
    @PostConstruct
    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public synchronized void refresh() {
        manual.reload();
        if (!settings.enabled()) {
            return;
        }
        health.reload();
        List<HealthReport> reports = health.current();
        Map<String, Health.Level> levels = new HashMap<>();
        reports.forEach(report -> levels.computeIfAbsent(report.keys(),
            keys -> HealthReports.healthFor(keys, reports).level()));
        if (!levels.equals(lastLevels)) {
            lastLevels = levels;
            evaluate();
        }
    }

    @Scheduled(fixedRateString = "${ratelimiter.adaptive.evaluation-interval-ms:300000}")
    public synchronized void evaluate() {
        if (!settings.enabled()) {
            return;
        }
        List<HealthReport> reports = health.current();
        Map<String, Adjustment> next = new HashMap<>();
        for (String key : traffic.keys()) {
            Adjustment adjustment = adjust(key, reports);
            if (adjustment != null) {
                next.put(key, adjustment);
            }
        }
        adjustments = next;
    }

    private Adjustment adjust(String key, List<HealthReport> reports) {
        Health state = HealthReports.healthFor(key, reports);
        TrafficChange change = traffic.changeOf(key);
        Step step = decide(state.level(), change.severity());
        if (step == null || step.confidence() < settings.minConfidenceThreshold()) {
            return null;
        }
        RateLimitConfig from = configuration.resolveConfig(key);
        RateLimitConfig to = from.withLimits(
            scale(from.getCapacity(), step.factor(), settings.minCapacity()), scale(from.getRefillRate(), step.factor(), 1));
        if (to.equals(from)) {
            return null;
        }
        return new Adjustment(from, to, step, Map.of("decision", step.reason(), "systemMetrics", describe(state),
            "traffic", String.format(Locale.ROOT, "%.1f tokens per second, usually %.1f", change.now(), change.usual())),
            Instant.now());
    }

    private static Step decide(Health.Level level, String severity) {
        if (level == Health.Level.OVERLOADED) {
            return new Step(0.7, 0.85, "The service reports that it is overloaded");
        }
        return switch (severity) {
            case "CRITICAL" -> new Step(0.6, 0.9, "Far more traffic than usual");
            case "HIGH", "MEDIUM" -> new Step(0.8, 0.75, "More traffic than usual");
            case "LOW" -> null;
            default -> switch (level) {
                case ROOM -> new Step(1.3, 0.75, "The service reports that it has room");
                case SOME_ROOM -> new Step(1.1, 0.65, "The service reports that it has some room");
                default -> null;
            };
        };
    }

    /** A limit that is already outside of the allowed range is not moved further out, but not pulled in either. */
    private int scale(int value, double factor, int smallest) {
        double most = settings.maxAdjustmentFactor();
        int lowest = Math.max(Math.min(smallest, value), (int) (value / most));
        int highest = Math.max(value, (int) Math.min(settings.maxCapacity(), value * most));
        return Math.clamp((long) (value * factor), lowest, highest);
    }

    private static String describe(Health health) {
        List<String> parts = new ArrayList<>();
        if (health.cpuUtilization() != null) {
            parts.add(String.format(Locale.ROOT, "CPU %.0f%%", health.cpuUtilization() * 100));
        }
        if (health.errorRate() != null) {
            parts.add(String.format(Locale.ROOT, "%.1f%% failed", health.errorRate() * 100));
        }
        if (health.responseTimeP95Ms() != null) {
            parts.add(String.format(Locale.ROOT, "95%% answered within %.0f ms", health.responseTimeP95Ms()));
        }
        return parts.isEmpty() ? "No service reported its health" : String.join(", ", parts);
    }

    /** @return the limits to enforce for a key that is configured like this */
    public RateLimitConfig applyTo(String key, RateLimitConfig config) {
        ManualLimit byHand = manual.values().get(key);
        if (byHand != null) {
            return config.withLimits(byHand.capacity(), byHand.refillRate());
        }
        Adjustment adjustment = adjustmentOf(key, config);
        return adjustment == null ? config
            : config.withLimits(adjustment.to().getCapacity(), adjustment.to().getRefillRate());
    }

    /** An adjustment of limits that have been changed since does not count. */
    private Adjustment adjustmentOf(String key, RateLimitConfig config) {
        Adjustment adjustment = adjustments.get(key);
        return adjustment != null && Limits.of(adjustment.from()).equals(Limits.of(config)) ? adjustment : null;
    }

    /** @return null if the limits of the key are not adjusted */
    public AdaptiveInfo infoFor(String key) {
        if (!adjustments.containsKey(key) || manual.values().containsKey(key)) {
            return null;
        }
        Adjustment adjustment = adjustmentOf(key, configuration.resolveConfig(key));
        return adjustment == null ? null : new AdaptiveInfo(Limits.of(adjustment.from()), Limits.of(adjustment.to()),
            adjustment.step().reason(), adjustment.since(), Duration.ofMillis(settings.evaluationIntervalMs()).toString());
    }

    AdaptiveStatus statusOf(String key) {
        RateLimitConfig config = configuration.resolveConfig(key);
        Limits limits = Limits.of(applyTo(key, config));
        ManualLimit byHand = manual.values().get(key);
        Adjustment adjustment = adjustmentOf(key, config);
        int learned = traffic.secondsLearned(key);
        AdaptiveStatus.Details details;
        if (byHand != null) {
            details = new AdaptiveStatus.Details("OVERRIDE", 1, limits,
                Map.of("decision", "Manual override: " + byHand.reason()));
        } else if (adjustment != null) {
            details = new AdaptiveStatus.Details("ADAPTIVE", adjustment.step().confidence(), limits, adjustment.reasoning());
        } else if (settings.enabled() && learned < TrafficWatch.ENOUGH) {
            details = new AdaptiveStatus.Details("LEARNING", 0, limits, Map.of("decision",
                "Knows " + learned + " of the " + TrafficWatch.ENOUGH + " seconds with traffic it needs"));
        } else {
            details = new AdaptiveStatus.Details("STATIC", 0, limits, Map.of());
        }
        return new AdaptiveStatus(key, limits, details, Instant.now());
    }

    public void setManualLimit(String key, ManualLimit limit) {
        manual.put(key, limit);
    }

    public void removeManualLimit(String key) {
        manual.remove(key);
    }

    Set<String> keysWithManualLimit() {
        return new TreeSet<>(manual.values().keySet());
    }
}
