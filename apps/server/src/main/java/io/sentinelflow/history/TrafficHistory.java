package io.sentinelflow.history;

import io.sentinelflow.history.TrafficReport.AlgorithmTotals;
import io.sentinelflow.history.TrafficReport.KeyTotals;
import io.sentinelflow.history.TrafficReport.Point;
import io.sentinelflow.history.TrafficReport.Totals;
import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.platform.storage.SharedStore.Increment;
import io.sentinelflow.platform.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.LongStream;

/**
 * Counts the checks of real callers per minute, 5 minutes and half hour. Load tests are left out.
 * Counting happens in memory and is written every few seconds, so a check never waits for it.
 */
@Service
public class TrafficHistory {

    /** How fine the numbers are and for how long they are kept. */
    enum Step {
        MINUTE(Duration.ofMinutes(1), Duration.ofHours(3)),
        FIVE_MINUTES(Duration.ofMinutes(5), Duration.ofDays(3)),
        // shortcut: zones 45 minutes off, such as Nepal, get reports that start up to 15 minutes early
        HALF_HOUR(Duration.ofMinutes(30), Duration.ofDays(70));

        final long seconds;
        final Duration keep;

        Step(Duration length, Duration keep) {
            this.seconds = length.toSeconds();
            this.keep = keep;
        }

        String totals(long bucket) {
            return "traffic:" + name() + ":" + bucket;
        }

        String details(long bucket) {
            return totals(bucket) + ":details";
        }
    }

    private static final Logger logger = LoggerFactory.getLogger(TrafficHistory.class);
    private static final int MAX_BUCKETS = 400;
    private static final int MAX_POINTS = 75;
    private static final int MAX_LISTED_KEYS = 50;
    /** Keys come from callers. Beyond this many per hour they are counted together. */
    private static final int MAX_KEYS_PER_HOUR = 500;
    private static final String LAST_USED = "api-key-last-used";

    private final SharedStore store;
    private final Clock clock;

    // Field names: a = allowed, r = rejected, t = microseconds; then p = API key, g = algorithm, k = key
    private final Map<String, Long> totals = new ConcurrentHashMap<>();
    private final Map<String, Long> details = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastUsed = new ConcurrentHashMap<>();
    private final Set<String> keysThisHour = ConcurrentHashMap.newKeySet();
    private long hour;

    @Autowired
    public TrafficHistory(SharedStore store) {
        this(store, Clock.systemUTC());
    }

    TrafficHistory(SharedStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    /** @param apiKeyId null when API keys are not required */
    public void record(String key, String algorithm, String apiKeyId, boolean allowed, long nanoseconds) {
        String outcome = allowed ? "a" : "r";
        boolean listed = keysThisHour.contains(key)
            || (keysThisHour.size() < MAX_KEYS_PER_HOUR && keysThisHour.add(key));
        totals.merge(outcome, 1L, Long::sum);
        if (apiKeyId != null) {
            totals.merge(outcome + ":p:" + apiKeyId, 1L, Long::sum);
            lastUsed.put(apiKeyId, clock.instant());
        }
        details.merge(outcome + ":g:" + algorithm, 1L, Long::sum);
        details.merge("t:g:" + algorithm, nanoseconds / 1000, Long::sum);
        details.merge(outcome + ":k:" + algorithm + ":" + (listed ? key : ""), 1L, Long::sum);
    }

    @Scheduled(fixedDelay = 5000)
    public synchronized void flush() {
        long now = clock.instant().getEpochSecond();
        if (hour != now / 3600) {
            hour = now / 3600;
            keysThisHour.clear();
        }
        Map<String, Long> newTotals = take(totals);
        if (newTotals.isEmpty()) {
            return;
        }
        Map<String, Long> newDetails = take(details);
        List<Increment> increments = new ArrayList<>();
        for (Step step : Step.values()) {
            long bucket = now / step.seconds;
            increments.add(new Increment(step.totals(bucket), newTotals, step.keep));
            increments.add(new Increment(step.details(bucket), newDetails, step.keep));
        }
        try {
            lastUsed.forEach((id, at) -> {
                store.put(LAST_USED, id, at.toString());
                lastUsed.remove(id, at);
            });
            // Last, because a failure after it would count everything again
            store.increment(increments);
        } catch (DataAccessException e) {
            logger.debug("Traffic history not written, trying again: {}", e.getMessage());
            newTotals.forEach((field, amount) -> totals.merge(field, amount, Long::sum));
            newDetails.forEach((field, amount) -> details.merge(field, amount, Long::sum));
        }
    }

    /** Rejections by key in the last minutes, on all instances. Without keys that are counted together. */
    public Map<String, Long> rejectedByKey(int minutes) {
        long now = clock.instant().getEpochSecond() / Step.MINUTE.seconds;
        List<String> buckets = LongStream.rangeClosed(now - minutes + 1, now).mapToObj(Step.MINUTE::details).toList();
        Map<String, Long> rejected = new HashMap<>();
        for (Map<String, String> entries : store.entries(buckets)) {
            entries.forEach((field, amount) -> {
                String[] parts = field.split(":", 4); // r:k:algorithm:key
                if (field.startsWith("r:k:") && !parts[3].isEmpty()) {
                    rejected.merge(parts[3], Long.parseLong(amount), Long::sum);
                }
            });
        }
        return rejected;
    }

    /** Moves the counters out. Each one exactly once, also while checks keep counting. */
    private static Map<String, Long> take(Map<String, Long> counters) {
        Map<String, Long> taken = new HashMap<>();
        for (String field : counters.keySet()) {
            taken.put(field, counters.remove(field));
        }
        return taken;
    }

    public TrafficReport report(Instant from, Instant to) {
        Instant now = clock.instant();
        Instant end = to.isAfter(now) ? now : to;
        if (!from.isBefore(end)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The start must be before the end and in the past");
        }
        if (from.isBefore(now.minus(Step.HALF_HOUR.keep))) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                "The history goes back " + Step.HALF_HOUR.keep.toDays() + " days");
        }

        Step step = stepFor(from, end, now);
        long first = from.getEpochSecond() / step.seconds;
        long last = (end.getEpochSecond() - 1) / step.seconds;
        long count = last - first + 1;
        List<Map<String, String>> buckets = store.entries(names(first, count, step, false));

        Totals previous = Instant.ofEpochSecond((first - count) * step.seconds).isBefore(now.minus(step.keep))
            ? null : sum(store.entries(names(first - count, count, step, false)), "");

        Map<String, Long> all = new HashMap<>();
        for (Map<String, String> bucket : store.entries(names(first, count, step, true))) {
            bucket.forEach((field, amount) -> all.merge(field, Long.parseLong(amount), Long::sum));
        }
        return new TrafficReport(Instant.ofEpochSecond(first * step.seconds), end, sum(buckets, ""), previous,
            points(buckets, first, step, end, ""), algorithms(all), keys(all));
    }

    /** Totals per API key id over the last 30 days. */
    public Map<String, Totals> apiKeyTotals(List<String> ids) {
        long now = clock.instant().getEpochSecond() / Step.HALF_HOUR.seconds;
        List<Map<String, String>> buckets = store.entries(names(now - 1439, 1440, Step.HALF_HOUR, false));
        Map<String, Totals> result = new HashMap<>();
        ids.forEach(id -> result.put(id, sum(buckets, ":p:" + id)));
        return result;
    }

    /** What one API key was used for in the last 7 days. */
    public List<Point> apiKeyUsage(String id) {
        long now = clock.instant().getEpochSecond() / Step.HALF_HOUR.seconds;
        List<Map<String, String>> buckets = store.entries(names(now - 335, 336, Step.HALF_HOUR, false));
        return points(buckets, now - 335, Step.HALF_HOUR, clock.instant(), ":p:" + id);
    }

    public Map<String, String> apiKeysLastUsed() {
        return store.entries(LAST_USED);
    }

    /** The finest step that still has the whole period. */
    private static Step stepFor(Instant from, Instant end, Instant now) {
        long length = Duration.between(from, end).toSeconds();
        for (Step step : Step.values()) {
            if (length / step.seconds <= MAX_BUCKETS && !from.isBefore(now.minus(step.keep))) {
                return step;
            }
        }
        return Step.HALF_HOUR;
    }

    private static List<String> names(long first, long count, Step step, boolean details) {
        return LongStream.range(first, first + count)
            .mapToObj(bucket -> details ? step.details(bucket) : step.totals(bucket)).toList();
    }

    private static List<Point> points(List<Map<String, String>> buckets, long first, Step step, Instant end, String of) {
        int perPoint = LongStream.of(1, 2, 3, 6, 12, 24, 48)
            .filter(size -> buckets.size() / size <= MAX_POINTS).mapToInt(size -> (int) size).findFirst().orElse(48);
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < buckets.size(); i += perPoint) {
            int next = Math.min(i + perPoint, buckets.size());
            Totals sum = sum(buckets.subList(i, next), of);
            long at = (first + i) * step.seconds;
            long until = Math.min((first + next) * step.seconds, end.getEpochSecond());
            points.add(new Point(Instant.ofEpochSecond(at), Math.max(1, until - at), sum.allowed(), sum.rejected()));
        }
        return points;
    }

    private static Totals sum(List<Map<String, String>> buckets, String of) {
        return new Totals(sumField(buckets, "a" + of), sumField(buckets, "r" + of));
    }

    private static long sumField(List<Map<String, String>> buckets, String field) {
        return buckets.stream().mapToLong(bucket -> Long.parseLong(bucket.getOrDefault(field, "0"))).sum();
    }

    private static List<AlgorithmTotals> algorithms(Map<String, Long> all) {
        return all.keySet().stream().filter(field -> field.startsWith("t:g:")).map(field -> field.substring(4))
            .map(algorithm -> {
                long allowed = all.getOrDefault("a:g:" + algorithm, 0L);
                long rejected = all.getOrDefault("r:g:" + algorithm, 0L);
                double averageMs = all.get("t:g:" + algorithm) / 1000.0 / Math.max(1, allowed + rejected);
                return new AlgorithmTotals(algorithm, allowed, rejected, averageMs);
            })
            .sorted(Comparator.comparingLong((AlgorithmTotals row) -> row.allowed() + row.rejected()).reversed())
            .toList();
    }

    private static List<KeyTotals> keys(Map<String, Long> all) {
        Map<String, KeyTotals> byKey = new HashMap<>();
        all.forEach((field, amount) -> {
            String[] parts = field.split(":", 4); // outcome, k, algorithm, key
            if ("k".equals(parts[1])) {
                boolean allowed = "a".equals(parts[0]);
                KeyTotals row = new KeyTotals(parts[3].isEmpty() ? null : parts[3], parts[2],
                    allowed ? amount : 0, allowed ? 0 : amount);
                byKey.merge(parts[3], row, (a, b) -> new KeyTotals(a.key(),
                    a.allowed() + a.rejected() >= b.allowed() + b.rejected() ? a.algorithm() : b.algorithm(),
                    a.allowed() + b.allowed(), a.rejected() + b.rejected()));
            }
        });
        return byKey.values().stream()
            .sorted(Comparator.comparingLong((KeyTotals row) -> row.allowed() + row.rejected()).reversed())
            .limit(MAX_LISTED_KEYS).toList();
    }
}
