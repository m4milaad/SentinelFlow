package io.sentinelflow.history;

import io.sentinelflow.platform.storage.InMemorySharedStore;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AccessLogTest {

    private final InMemorySharedStore store = new InMemorySharedStore();

    private int savedAfter(int checks, int maxEntries) {
        AccessLog log = new AccessLog(store, new ObjectMapper(), maxEntries);
        for (int i = 0; i < checks; i++) {
            log.record(new AccessLog.Entry(Instant.now(), "user:1", null, "127.0.0.1", 200, 1, 0.1));
        }
        log.flush();
        return log.find(null, null, null, Integer.MAX_VALUE).size();
    }

    @Test
    void leavesOutChecksWhenTheQueueIsFull() {
        assertEquals(10_000, savedAfter(10_001, 20_000));
    }

    @Test
    void savesNothingWhenTurnedOff() {
        assertEquals(0, savedAfter(1, 0));
    }
}
