package io.sentinelflow.ratelimit;

import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.ratelimit.RateLimiterConfiguration.KeyConfig;
import io.sentinelflow.ratelimit.api.DefaultConfigRequest;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Limits that are changed while the server runs. They are laid over the ones from application.properties,
 * survive a restart and reach other instances within a few seconds.
 */
@Service
public class SavedLimits {

    private static final Logger logger = LoggerFactory.getLogger(SavedLimits.class);
    private static final String DEFAULT = "limits:default";
    private static final String KEYS = "limits:keys";
    private static final String PATTERNS = "limits:patterns";
    /** Stored for a removed limit that application.properties would bring back. */
    private static final String REMOVED = "null";

    private final SharedStore store;
    private final ObjectMapper json;
    private final RateLimiterConfiguration configuration;
    private final ConfigurationResolver resolver;
    private final RateLimitConfig configuredDefault;
    private final Map<String, KeyConfig> configuredKeys;
    private final Map<String, KeyConfig> configuredPatterns;
    private List<Map<String, String>> applied = List.of(Map.of(), Map.of(), Map.of());
    private boolean loadFailed;

    public SavedLimits(SharedStore store, ObjectMapper json, RateLimiterConfiguration configuration,
                       ConfigurationResolver resolver) {
        this.store = store;
        this.json = json;
        this.configuration = configuration;
        this.resolver = resolver;
        this.configuredDefault = configuration.getDefaultConfig();
        this.configuredKeys = configuration.getKeys();
        this.configuredPatterns = configuration.getPatterns();
    }

    /** With Redis down the last known limits stay in force. */
    @PostConstruct
    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void reload() {
        try {
            load();
            loadFailed = false;
        } catch (DataAccessException e) {
            if (!loadFailed) {
                logger.warn("Could not load the saved limits, keeping the known ones: {}", e.getMessage());
            }
            loadFailed = true;
        }
    }

    public void putKey(String key, KeyConfig limit) {
        store.put(KEYS, key, json.writeValueAsString(limit));
        load();
    }

    public void putPattern(String pattern, KeyConfig limit) {
        store.put(PATTERNS, pattern, json.writeValueAsString(limit));
        load();
    }

    /** @return whether the key had a limit of its own */
    public boolean removeKey(String key) {
        return remove(KEYS, key, configuredKeys);
    }

    public void removePattern(String pattern) {
        remove(PATTERNS, pattern, configuredPatterns);
    }

    /** Changes the values that are not null. */
    public void changeDefault(DefaultConfigRequest change) {
        putDefault("capacity", change.getCapacity());
        putDefault("refillRate", change.getRefillRate());
        putDefault("cleanupIntervalMs", change.getCleanupIntervalMs());
        putDefault("algorithm", change.getAlgorithm());
        putDefault("testMode", change.getTestMode());
        putDefault("windowSeconds", change.getWindowSeconds());
        load();
    }

    private void putDefault(String field, Object value) {
        if (value != null) {
            store.put(DEFAULT, field, value.toString());
        }
    }

    /** Answers from the store, because another instance may have changed the limit a moment ago. */
    private boolean remove(String hash, String name, Map<String, KeyConfig> configured) {
        boolean existed;
        if (configured.containsKey(name)) {
            existed = !REMOVED.equals(store.entries(hash).get(name));
            store.put(hash, name, REMOVED);
        } else {
            existed = store.remove(hash, name);
        }
        load();
        return existed;
    }

    private synchronized void load() {
        List<Map<String, String>> saved = store.entries(List.of(DEFAULT, KEYS, PATTERNS));
        if (saved.equals(applied)) {
            return;
        }
        configuration.replace(savedDefault(saved.get(0)),
            merge(configuredKeys, saved.get(1)), merge(configuredPatterns, saved.get(2)));
        resolver.clearCache();
        applied = saved;
    }

    private RateLimitConfig savedDefault(Map<String, String> saved) {
        RateLimitConfig configured = configuredDefault;
        return new RateLimitConfig(
            field(saved, "capacity", Integer::valueOf, configured.getCapacity()),
            field(saved, "refillRate", Integer::valueOf, configured.getRefillRate()),
            field(saved, "cleanupIntervalMs", Long::valueOf, configured.getCleanupIntervalMs()),
            field(saved, "algorithm", RateLimitAlgorithm::valueOf, configured.getAlgorithm()),
            field(saved, "testMode", Boolean::valueOf, configured.isTestMode()),
            field(saved, "windowSeconds", Integer::valueOf, configured.getWindowSeconds()));
    }

    private static <T> T field(Map<String, String> saved, String name, Function<String, T> parse, T configured) {
        String value = saved.get(name);
        if (value == null) {
            return configured;
        }
        try {
            return parse.apply(value);
        } catch (IllegalArgumentException e) {
            logger.warn("Ignoring the unreadable saved default {}: {}", name, e.getMessage());
            return configured;
        }
    }

    private Map<String, KeyConfig> merge(Map<String, KeyConfig> configured, Map<String, String> saved) {
        Map<String, KeyConfig> merged = new HashMap<>(configured);
        saved.forEach((name, value) -> {
            try {
                KeyConfig limit = json.readValue(value, KeyConfig.class);
                if (limit != null) {
                    merged.put(name, limit);
                } else {
                    merged.remove(name);
                }
            } catch (JacksonException e) {
                logger.warn("Ignoring an unreadable saved limit: {}", e.getOriginalMessage());
            }
        });
        return merged;
    }
}
