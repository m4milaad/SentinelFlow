package io.sentinelflow.history;

import io.sentinelflow.platform.storage.SharedStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/** The latest rate limit checks. Written in the background, so a check never waits for it. */
@Service
public class AccessLog {

    /** @param apiKeyId null when the caller had no valid API key */
    public record Entry(Instant at, String key, String apiKeyId, String address, int status, int tokens,
                        double milliseconds) {}

    private static final Logger logger = LoggerFactory.getLogger(AccessLog.class);
    private static final String LIST = "access-log";

    private final SharedStore store;
    private final ObjectMapper json;
    private final int maxEntries;
    // shortcut: more than 10,000 checks per second are not all logged. Write more often if every one matters.
    private final BlockingQueue<Entry> pending = new ArrayBlockingQueue<>(10_000);

    public AccessLog(SharedStore store, ObjectMapper json,
                     @Value("${ratelimiter.access-log.max-entries:10000}") int maxEntries) {
        this.store = store;
        this.json = json;
        this.maxEntries = maxEntries;
    }

    public void record(Entry entry) {
        if (maxEntries > 0 && !pending.offer(entry)) {
            logger.debug("Access log is full, leaving out a check");
        }
    }

    @Scheduled(fixedDelay = 1000)
    public void flush() {
        List<Entry> entries = new ArrayList<>();
        pending.drainTo(entries);
        if (entries.isEmpty()) {
            return;
        }
        try {
            store.prepend(LIST, entries.stream().map(json::writeValueAsString).toList(), maxEntries);
        } catch (DataAccessException e) {
            logger.debug("Access log not written, trying again: {}", e.getMessage());
            entries.forEach(pending::offer);
        }
    }

    /** Newest first. Every filter is optional. */
    public List<Entry> find(String apiKeyId, String keyPart, Integer status, int limit) {
        return store.list(LIST).stream()
            .map(line -> json.readValue(line, Entry.class))
            .filter(entry -> apiKeyId == null || apiKeyId.equals(entry.apiKeyId()))
            .filter(entry -> keyPart == null || entry.key().contains(keyPart))
            .filter(entry -> status == null || status == entry.status())
            .sorted(Comparator.comparing(Entry::at).reversed())
            .limit(limit)
            .toList();
    }
}
