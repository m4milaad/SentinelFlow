package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.api.ConfigurationResponse;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * The limits: the default, those of single keys and those of patterns. All of them live in one immutable
 * {@link Snapshot}, so a request never sees a change half done. A {@link KeyConfig} is read when it is put in:
 * changing the object afterwards has no effect.
 */
@Configuration
@ConfigurationProperties(prefix = "ratelimiter")
public class RateLimiterConfiguration {

    private static final Logger logger = LoggerFactory.getLogger(RateLimiterConfiguration.class);

    private final AtomicReference<Snapshot> snapshot = new AtomicReference<>(Snapshot.of(
        new RateLimitConfig(10, 2, 60_000, RateLimitAlgorithm.TOKEN_BUCKET), Map.of(), Map.of()));

    public static class KeyConfig {
        private int capacity;
        private int refillRate;
        private Long cleanupIntervalMs;
        private RateLimitAlgorithm algorithm;
        private boolean testMode;
        private Integer windowSeconds;
        
        public int getCapacity() {
            return capacity;
        }
        
        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }
        
        public int getRefillRate() {
            return refillRate;
        }
        
        public void setRefillRate(int refillRate) {
            this.refillRate = refillRate;
        }
        
        public Long getCleanupIntervalMs() {
            return cleanupIntervalMs;
        }
        
        public void setCleanupIntervalMs(Long cleanupIntervalMs) {
            this.cleanupIntervalMs = cleanupIntervalMs;
        }
        
        public RateLimitAlgorithm getAlgorithm() {
            return algorithm;
        }
        
        public void setAlgorithm(RateLimitAlgorithm algorithm) {
            this.algorithm = algorithm;
        }

        /** Count and report, but let requests over the limit pass. */
        public boolean isTestMode() {
            return testMode;
        }

        public void setTestMode(boolean testMode) {
            this.testMode = testMode;
        }

        /** For the algorithms with windows. Null for their usual length. */
        public Integer getWindowSeconds() {
            return windowSeconds;
        }

        public void setWindowSeconds(Integer windowSeconds) {
            this.windowSeconds = windowSeconds;
        }
    }
    
    /** Everything a request needs, worked out when the limits change. Patterns are in order of precedence. */
    record Snapshot(RateLimitConfig defaults, Map<String, KeyConfig> keys, Map<String, KeyConfig> patterns,
                    Map<String, RateLimitConfig> keyLimits, List<PatternLimit> patternLimits) {

        static Snapshot of(RateLimitConfig defaults, Map<String, KeyConfig> keys, Map<String, KeyConfig> patterns) {
            return new Snapshot(defaults, Map.copyOf(keys), Map.copyOf(patterns),
                keys.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> limit(entry.getValue(), defaults))),
                // The longest pattern is the most specific one
                patterns.keySet().stream()
                    .sorted(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()).reversed())
                    .map(pattern -> new PatternLimit(pattern, limit(patterns.get(pattern), defaults)))
                    .toList());
        }

        /** What a key or pattern does not set comes from the default. */
        private static RateLimitConfig limit(KeyConfig own, RateLimitConfig defaults) {
            // The window belongs to the algorithm, so the default one only comes along with the default algorithm
            Integer windowSeconds = own.getWindowSeconds() == null && own.getAlgorithm() == null
                ? defaults.getWindowSeconds() : own.getWindowSeconds();
            return new RateLimitConfig(
                own.getCapacity() > 0 ? own.getCapacity() : defaults.getCapacity(),
                own.getRefillRate() > 0 ? own.getRefillRate() : defaults.getRefillRate(),
                own.getCleanupIntervalMs() != null && own.getCleanupIntervalMs() > 0
                    ? own.getCleanupIntervalMs() : defaults.getCleanupIntervalMs(),
                own.getAlgorithm() != null ? own.getAlgorithm() : defaults.getAlgorithm(),
                own.isTestMode(), windowSeconds);
        }
    }

    record PatternLimit(String pattern, RateLimitConfig limit) {
    }

    Snapshot snapshot() {
        return snapshot.get();
    }

    /** The default, keys and patterns as they were at one moment. */
    public ConfigurationResponse describe() {
        Snapshot current = snapshot();
        RateLimitConfig defaults = current.defaults();
        return new ConfigurationResponse(defaults.getCapacity(), defaults.getRefillRate(),
            defaults.getCleanupIntervalMs(), defaults.getAlgorithm(), current.keys(), current.patterns(),
            defaults.isTestMode(), defaults.getWindowSeconds());
    }

    /** Swaps all limits at once. */
    void replace(RateLimitConfig defaults, Map<String, KeyConfig> keys, Map<String, KeyConfig> patterns) {
        snapshot.set(Snapshot.of(defaults, keys, patterns));
    }

    /** A wrong number in application.properties would otherwise only show as refused requests. */
    @PostConstruct
    void validate() {
        Snapshot current = snapshot();
        RateLimitConfig defaults = current.defaults();
        if (defaults.getCleanupIntervalMs() < 1) {
            throw new IllegalStateException(
                "ratelimiter.cleanup-interval-ms must be at least 1, but is " + defaults.getCleanupIntervalMs());
        }
        if (!defaults.makesSense()) {
            logger.warn("The default limit refuses every request, check ratelimiter.capacity={}, "
                    + "ratelimiter.refill-rate={} and ratelimiter.window-seconds={}",
                    defaults.getCapacity(), defaults.getRefillRate(), defaults.getWindowSeconds());
        }
        warnAboutNegatives("ratelimiter.keys", current.keys());
        warnAboutNegatives("ratelimiter.patterns", current.patterns());
    }

    private static void warnAboutNegatives(String property, Map<String, KeyConfig> limits) {
        limits.forEach((name, limit) -> {
            if (limit.getCapacity() < 0 || limit.getRefillRate() < 0
                    || limit.getCleanupIntervalMs() != null && limit.getCleanupIntervalMs() < 0
                    || limit.getWindowSeconds() != null && limit.getWindowSeconds() < 1) {
                logger.warn("{}[{}] has a number below zero, or a window below one second", property, name);
            }
        });
    }

    public int getCapacity() {
        return getDefaultConfig().getCapacity();
    }

    public void setCapacity(int capacity) {
        changeDefaults(old -> new RateLimitConfig(capacity, old.getRefillRate(), old.getCleanupIntervalMs(),
            old.getAlgorithm(), old.isTestMode(), old.getWindowSeconds()));
    }

    public int getRefillRate() {
        return getDefaultConfig().getRefillRate();
    }

    public void setRefillRate(int refillRate) {
        changeDefaults(old -> new RateLimitConfig(old.getCapacity(), refillRate, old.getCleanupIntervalMs(),
            old.getAlgorithm(), old.isTestMode(), old.getWindowSeconds()));
    }

    public long getCleanupIntervalMs() {
        return getDefaultConfig().getCleanupIntervalMs();
    }

    public void setCleanupIntervalMs(long cleanupIntervalMs) {
        changeDefaults(old -> new RateLimitConfig(old.getCapacity(), old.getRefillRate(), cleanupIntervalMs,
            old.getAlgorithm(), old.isTestMode(), old.getWindowSeconds()));
    }

    public RateLimitAlgorithm getAlgorithm() {
        return getDefaultConfig().getAlgorithm();
    }

    public void setAlgorithm(RateLimitAlgorithm algorithm) {
        changeDefaults(old -> new RateLimitConfig(old.getCapacity(), old.getRefillRate(), old.getCleanupIntervalMs(),
            algorithm, old.isTestMode(), old.getWindowSeconds()));
    }

    public boolean isTestMode() {
        return getDefaultConfig().isTestMode();
    }

    public void setTestMode(boolean testMode) {
        changeDefaults(old -> new RateLimitConfig(old.getCapacity(), old.getRefillRate(), old.getCleanupIntervalMs(),
            old.getAlgorithm(), testMode, old.getWindowSeconds()));
    }

    public Integer getWindowSeconds() {
        return getDefaultConfig().getWindowSeconds();
    }

    public void setWindowSeconds(Integer windowSeconds) {
        changeDefaults(old -> new RateLimitConfig(old.getCapacity(), old.getRefillRate(), old.getCleanupIntervalMs(),
            old.getAlgorithm(), old.isTestMode(), windowSeconds));
    }

    private void changeDefaults(UnaryOperator<RateLimitConfig> change) {
        snapshot.updateAndGet(old -> Snapshot.of(change.apply(old.defaults()), old.keys(), old.patterns()));
    }

    /** Unmodifiable: change it with {@link #putKey} and {@link #removeKey}. */
    public Map<String, KeyConfig> getKeys() {
        return snapshot().keys();
    }

    public void setKeys(Map<String, KeyConfig> keys) {
        snapshot.updateAndGet(old -> Snapshot.of(old.defaults(), keys != null ? keys : Map.of(), old.patterns()));
    }

    public void putKey(String key, KeyConfig config) {
        snapshot.updateAndGet(old -> Snapshot.of(old.defaults(), with(old.keys(), key, config), old.patterns()));
    }

    public KeyConfig removeKey(String key) {
        Snapshot before = snapshot.getAndUpdate(
            old -> Snapshot.of(old.defaults(), with(old.keys(), key, null), old.patterns()));
        return before.keys().get(key);
    }

    /** Unmodifiable: change it with {@link #putPattern} and {@link #removePattern}. */
    public Map<String, KeyConfig> getPatterns() {
        return snapshot().patterns();
    }

    public void setPatterns(Map<String, KeyConfig> patterns) {
        snapshot.updateAndGet(old -> Snapshot.of(old.defaults(), old.keys(), patterns != null ? patterns : Map.of()));
    }

    public void putPattern(String pattern, KeyConfig config) {
        snapshot.updateAndGet(old -> Snapshot.of(old.defaults(), old.keys(), with(old.patterns(), pattern, config)));
    }

    public KeyConfig removePattern(String pattern) {
        Snapshot before = snapshot.getAndUpdate(
            old -> Snapshot.of(old.defaults(), old.keys(), with(old.patterns(), pattern, null)));
        return before.patterns().get(pattern);
    }

    /** A copy with the limit of one name changed, or removed if there is none. */
    private static Map<String, KeyConfig> with(Map<String, KeyConfig> limits, String name, KeyConfig limit) {
        Map<String, KeyConfig> changed = new HashMap<>(limits);
        if (limit != null) {
            changed.put(name, limit);
        } else {
            changed.remove(name);
        }
        return changed;
    }

    /**
     * Get the default rate limit configuration.
     */
    public RateLimitConfig getDefaultConfig() {
        return snapshot().defaults();
    }
}