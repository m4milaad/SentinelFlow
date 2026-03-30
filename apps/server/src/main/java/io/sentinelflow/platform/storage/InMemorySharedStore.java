package io.sentinelflow.platform.storage;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Used when Redis is turned off. One instance only, and empty again after a restart. */
@Component
@ConditionalOnProperty(name = "ratelimiter.redis.enabled", havingValue = "false")
public class InMemorySharedStore implements SharedStore {

    private final Map<String, Map<String, String>> hashes = new HashMap<>();
    private final Map<String, Long> hashExpiry = new HashMap<>();
    private final Map<String, List<String>> lists = new HashMap<>();
    private final Map<String, Long> locks = new HashMap<>();

    @Override
    public synchronized Map<String, String> entries(String hash) {
        removeExpired();
        return new HashMap<>(hashes.getOrDefault(hash, Map.of()));
    }

    @Override
    public synchronized List<Map<String, String>> entries(List<String> names) {
        return names.stream().map(this::entries).toList();
    }

    @Override
    public synchronized void put(String hash, String field, String value) {
        hashes.computeIfAbsent(hash, h -> new HashMap<>()).put(field, value);
    }

    @Override
    public synchronized boolean remove(String hash, String field) {
        Map<String, String> entries = hashes.get(hash);
        return entries != null && entries.remove(field) != null;
    }

    @Override
    public synchronized void increment(List<Increment> increments) {
        removeExpired();
        for (Increment increment : increments) {
            Map<String, String> entries = hashes.computeIfAbsent(increment.hash(), h -> new HashMap<>());
            increment.amounts().forEach((field, amount) ->
                entries.merge(field, amount.toString(), (a, b) -> String.valueOf(Long.parseLong(a) + Long.parseLong(b))));
            hashExpiry.put(increment.hash(), System.currentTimeMillis() + increment.timeToLive().toMillis());
        }
    }

    @Override
    public synchronized void prepend(String name, List<String> values, int maxSize) {
        List<String> all = new ArrayList<>(values.reversed());
        all.addAll(lists.getOrDefault(name, List.of()));
        lists.put(name, new ArrayList<>(all.subList(0, Math.min(maxSize, all.size()))));
    }

    @Override
    public synchronized List<String> list(String name) {
        return List.copyOf(lists.getOrDefault(name, List.of()));
    }

    @Override
    public synchronized boolean tryLock(String name, Duration timeToLive) {
        long now = System.currentTimeMillis();
        locks.values().removeIf(until -> until <= now);
        return locks.putIfAbsent(name, now + timeToLive.toMillis()) == null;
    }

    @Override
    public synchronized void unlock(String name) {
        locks.remove(name);
    }

    private void removeExpired() {
        long now = System.currentTimeMillis();
        hashExpiry.entrySet().removeIf(entry -> {
            boolean expired = entry.getValue() <= now;
            if (expired) {
                hashes.remove(entry.getKey());
            }
            return expired;
        });
    }
}
