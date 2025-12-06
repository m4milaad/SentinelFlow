package io.sentinelflow.ratelimit;

import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Limits by key, and the thread that forgets the ones that are unused again. An entry is forgotten only then,
 * because forgetting a used limiter gives its quota back.
 */
final class LimiterStore<E extends LimiterStore.Entry> implements AutoCloseable {

    static final int MAX_KEYS = 1_000_000;

    static class Entry {
        /** Null when the counting happens elsewhere and the entry only remembers that the key is in use. */
        final RateLimiter rateLimiter;
        final RateLimitConfig config;
        volatile long lastUsed;

        Entry(RateLimiter rateLimiter, RateLimitConfig config) {
            this.rateLimiter = rateLimiter;
            this.config = config;
        }
    }

    /** Makes the entry for a new key, or for a key whose limit changed. */
    interface Factory<E> {
        E create(String key, RateLimitConfig config, E previous);
    }

    private final ConcurrentMap<String, E> entries = new ConcurrentHashMap<>();
    private final AtomicLong nextEarlyCleanUp = new AtomicLong();
    private final ScheduledThreadPoolExecutor executor;
    private final Factory<E> factory;
    private final LongSupplier clock;
    private final int maxKeys;
    private final Logger logger;

    LimiterStore(String threadName, long cleanupIntervalMs, LongSupplier clock, int maxKeys, Factory<E> factory,
                 Logger logger) {
        this.clock = clock;
        this.maxKeys = maxKeys;
        this.factory = factory;
        this.logger = logger;
        // A store that is closed drops a late request for an early clean-up
        this.executor = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().name(threadName).factory(),
            new ThreadPoolExecutor.DiscardPolicy());
        executor.scheduleWithFixedDelay(() -> forget(false), cleanupIntervalMs, cleanupIntervalMs, TimeUnit.MILLISECONDS);
    }

    /** The entry of a key with this limit, created or changed as needed. */
    E get(String key, RateLimitConfig config) {
        // Without locks while the entry is so recent that no clean-up can take it before the caller is done
        E entry = entries.get(key);
        long now = clock.getAsLong();
        if (entry != null && entry.config.equals(config) && now - entry.lastUsed < config.getCleanupIntervalMs() / 2) {
            entry.lastUsed = now;
            return entry;
        }
        entry = entries.compute(key, (name, old) -> {
            E next = old != null && old.config.equals(config) ? old : factory.create(name, config, old);
            next.lastUsed = clock.getAsLong();
            return next;
        });
        if (entries.size() >= maxKeys) {
            cleanUpEarly();
        }
        return entry;
    }

    /** The entry of a key, or null. */
    E find(String key) {
        return entries.get(key);
    }

    /** A live view. Removing from it forgets the limits. */
    Set<String> keys() {
        return entries.keySet();
    }

    /** A copy. */
    Map<String, E> snapshot() {
        return new HashMap<>(entries);
    }

    boolean remove(String key) {
        return entries.remove(key) != null;
    }

    void clear() {
        entries.clear();
    }

    int size() {
        return entries.size();
    }

    /** Forgets the entries that were idle for their clean-up interval and are unused again. */
    void cleanUp() {
        forget(false);
    }

    /** At most once a second, so that a flood of new keys does not keep the thread cleaning. */
    private void cleanUpEarly() {
        long now = System.nanoTime();
        long next = nextEarlyCleanUp.get();
        if ((next == 0 || now - next >= 0)
                && nextEarlyCleanUp.compareAndSet(next, now + TimeUnit.SECONDS.toNanos(1))) {
            executor.execute(() -> forget(true));
        }
    }

    private void forget(boolean full) {
        long now = clock.getAsLong();
        int removed = 0;
        for (String key : entries.keySet()) {
            // Decided under the key's lock, so nobody can take the entry between the decision and the removal
            boolean[] gone = new boolean[1];
            entries.computeIfPresent(key, (name, entry) -> {
                long idle = now - entry.lastUsed;
                gone[0] = (full || idle > entry.config.getCleanupIntervalMs())
                    && (entry.rateLimiter == null || entry.rateLimiter.isUnused());
                if (gone[0]) {
                    logger.debug("Cleaning up expired bucket: key={}, last_access={}ms_ago", name, idle);
                }
                return gone[0] ? null : entry;
            });
            removed += gone[0] ? 1 : 0;
        }
        if (removed > 0) {
            logger.info("Bucket cleanup completed: removed={}, remaining={}", removed, entries.size());
        }
        if (full && entries.size() >= maxKeys) {
            forgetLongestUnused();
        }
    }

    /**
     * Keys come from callers, so a flood of made up keys could fill the heap. Forgetting a used limiter gives one
     * caller its quota back; running out of memory ends limiting for everybody.
     */
    private void forgetLongestUnused() {
        record Use(String key, long at) {
        }
        List<Use> uses = new ArrayList<>(entries.size());
        // A copy of the times, which keep changing while we sort
        entries.forEach((key, entry) -> uses.add(new Use(key, entry.lastUsed)));
        uses.sort(Comparator.comparingLong(Use::at));
        int excess = Math.max(0, uses.size() - (int) (maxKeys * 0.9));
        uses.subList(0, excess).forEach(use -> entries.remove(use.key()));
        logger.warn("Too many rate limit keys (limit {}): forgot the {} longest unused ones, with what they had used",
            maxKeys, excess);
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
