package io.sentinelflow.history;

import io.sentinelflow.platform.storage.SharedStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

/** Who changed what, for the settings that signed-in people can change. */
@Service
public class ChangeLog {

    /** @param sent the body of the request without secrets, or null */
    public record Change(Instant at, String user, String address, String method, String path, int status,
                         JsonNode sent) {}

    private static final Logger logger = LoggerFactory.getLogger("io.sentinelflow.changes");
    private static final String LIST = "admin:changes";

    private final SharedStore store;
    private final ObjectMapper json;
    private final int maxEntries;

    public ChangeLog(SharedStore store, ObjectMapper json,
                     @Value("${ratelimiter.change-log.max-entries:2000}") int maxEntries) {
        this.store = store;
        this.json = json;
        this.maxEntries = maxEntries;
    }

    /** Also written to the server log, which keeps it when Redis is down or the list is full. */
    public void record(Change change) {
        logger.info("{} {} by {} from {}: {}", change.method(), clean(change.path()), clean(change.user()),
            change.address(), change.status());
        if (maxEntries <= 0) {
            return;
        }
        try {
            store.prepend(LIST, List.of(json.writeValueAsString(change)), maxEntries);
        } catch (DataAccessException e) {
            logger.warn("The change could not be saved, only this log has it: {}", e.getMessage());
        }
    }

    /** Newest first. Every filter is optional. */
    public List<Change> find(String user, String pathPart, int limit) {
        return store.list(LIST).stream()
            .map(line -> json.readValue(line, Change.class))
            .filter(change -> user == null || user.equals(change.user()))
            .filter(change -> pathPart == null || change.path().contains(pathPart))
            .limit(limit)
            .toList();
    }

    private static String clean(String text) {
        return text.replaceAll("\\p{Cntrl}", "_");
    }
}
