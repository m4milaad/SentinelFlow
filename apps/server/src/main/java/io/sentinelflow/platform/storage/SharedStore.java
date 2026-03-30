package io.sentinelflow.platform.storage;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * What the server has to remember besides the limit counters: API keys, traffic history, reports.
 * In Redis it is shared by all instances and survives a restart. Without Redis it lives in memory.
 * Redis failures surface as {@link org.springframework.dao.DataAccessException}.
 */
public interface SharedStore {

    record Increment(String hash, Map<String, Long> amounts, Duration timeToLive) {
        public Increment {
            amounts = Map.copyOf(amounts);
        }
    }

    Map<String, String> entries(String hash);

    /** The entries of many hashes in one round trip, in the same order. */
    List<Map<String, String>> entries(List<String> hashes);

    void put(String hash, String field, String value);

    boolean remove(String hash, String field);

    /** Adds to counters in one round trip. */
    void increment(List<Increment> increments);

    /** Puts values in front of a list, the last one first, and cuts it to the given size. */
    void prepend(String list, List<String> values, int maxSize);

    List<String> list(String list);

    /** @return true for the one caller that gets the lock. It ends by itself. */
    boolean tryLock(String name, Duration timeToLive);

    void unlock(String name);
}
