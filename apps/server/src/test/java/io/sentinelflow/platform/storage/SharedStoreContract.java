package io.sentinelflow.platform.storage;

import io.sentinelflow.platform.storage.SharedStore.Increment;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Both stores must behave the same. */
abstract class SharedStoreContract {

    private final String name = "test-" + UUID.randomUUID();

    abstract SharedStore store();

    @Test
    void keepsAndRemovesEntries() {
        SharedStore store = store();
        store.put(name, "a", "1");
        store.put(name, "b", "é");
        assertEquals(Map.of("a", "1", "b", "é"), store.entries(name));
        assertTrue(store.remove(name, "a"));
        assertFalse(store.remove(name, "a"));
        assertEquals(List.of(Map.of(), Map.of("b", "é")), store.entries(List.of(name + "-none", name)));
    }

    @Test
    void addsUpAndForgetsCounters() throws Exception {
        SharedStore store = store();
        Increment increment = new Increment(name, Map.of("a", 2L, "b", 1L), Duration.ofMillis(400));
        store.increment(List.of(increment, increment));
        assertEquals(Map.of("a", "4", "b", "2"), store.entries(name));
        Thread.sleep(600);
        assertEquals(Map.of(), store.entries(name));
    }

    @Test
    void cutsListsAndPutsTheNewestFirst() {
        SharedStore store = store();
        store.prepend(name, List.of("1", "2"), 3);
        store.prepend(name, List.of("3", "4"), 3);
        assertEquals(List.of("4", "3", "2"), store.list(name));
    }

    @Test
    void givesALockToOneCaller() throws Exception {
        SharedStore store = store();
        assertTrue(store.tryLock(name, Duration.ofMillis(300)));
        assertFalse(store.tryLock(name, Duration.ofMillis(300)));
        Thread.sleep(500);
        assertTrue(store.tryLock(name, Duration.ofMinutes(1)));
        store.unlock(name);
        assertTrue(store.tryLock(name, Duration.ofMinutes(1)));
    }
}
