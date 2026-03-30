package io.sentinelflow.platform.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.Map;

/**
 * Settings of one kind by name. Reads use a copy in memory. Call {@link #reload()} every few seconds, so changes
 * made by other instances arrive.
 */
public final class SavedMap<T> {

    private static final Logger logger = LoggerFactory.getLogger(SavedMap.class);

    private final SharedStore store;
    private final ObjectMapper json;
    private final String hash;
    private final Class<T> type;
    private Map<String, String> loaded = Map.of();
    private volatile Map<String, T> values = Map.of();
    private boolean loadFailed;

    public SavedMap(SharedStore store, ObjectMapper json, String hash, Class<T> type) {
        this.store = store;
        this.json = json;
        this.hash = hash;
        this.type = type;
    }

    public Map<String, T> values() {
        return values;
    }

    public void put(String name, T value) {
        store.put(hash, name, json.writeValueAsString(value));
        load();
    }

    /** @return whether there was one */
    public boolean remove(String name) {
        boolean removed = store.remove(hash, name);
        load();
        return removed;
    }

    /**
     * With Redis down the last known values stay in force.
     *
     * @return whether something changed
     */
    public synchronized boolean reload() {
        try {
            boolean changed = load();
            loadFailed = false;
            return changed;
        } catch (DataAccessException e) {
            if (!loadFailed) {
                logger.warn("Could not load {}, keeping the known values: {}", hash, e.getMessage());
            }
            loadFailed = true;
            return false;
        }
    }

    private synchronized boolean load() {
        Map<String, String> saved = store.entries(hash);
        if (saved.equals(loaded)) {
            return false;
        }
        Map<String, T> read = new HashMap<>();
        saved.forEach((name, value) -> {
            try {
                read.put(name, json.readValue(value, type));
            } catch (JacksonException e) {
                logger.warn("Ignoring an unreadable entry in {}: {}", hash, e.getOriginalMessage());
            }
        });
        values = Map.copyOf(read);
        loaded = saved;
        return true;
    }
}
