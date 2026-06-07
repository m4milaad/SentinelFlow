package io.sentinelflow.adaptive;

import io.sentinelflow.security.abuse.AnomalyEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Learns the usual traffic of each key and reports a key that suddenly gets far more. Only seconds with traffic count,
 * so a key that is used once an hour does not look like an attack each time.
 */
@Component
public class TrafficWatch {

    private static final Logger logger = LoggerFactory.getLogger(TrafficWatch.class);

    static final int LATEST = 10;
    static final int ENOUGH = 100;
    private static final int MEMORY = 1000;
    // Statistics alone would also report a harmless rise of very even traffic
    private static final double ABUSE_FACTOR = 3;
    private static final long FORGET_AFTER_SECONDS = 3600;

    private final Map<String, Traffic> keys = new ConcurrentHashMap<>();
    private final ApplicationEventPublisher events;

    public TrafficWatch(ApplicationEventPublisher events) {
        this.events = events;
    }

    /** Guarded by itself. */
    private static final class Traffic {
        private long second;
        private double tokens;
        // The latest seconds, as a ring. A second counts as usual only when it leaves it
        private final double[] latest = new double[LATEST];
        private long finished;
        private int learned;
        private double usual;
        private double variance;

        void finishSecond() {
            int slot = (int) (finished % LATEST);
            if (finished >= LATEST) {
                learn(latest[slot]);
            }
            latest[slot] = tokens;
            finished++;
            tokens = 0;
        }

        /** The mean and variance of all values, and after MEMORY of them one that slowly forgets the old ones. */
        private void learn(double value) {
            learned = Math.min(learned + 1, MEMORY);
            double difference = value - usual;
            usual += difference / learned;
            variance += (difference * (value - usual) - variance) / learned;
        }

        TrafficChange change() {
            double now = Arrays.stream(latest).average().orElse(0);
            // Even traffic has almost no deviation, and then 3 instead of 2 requests would be an alarm
            double deviation = Math.max(Math.sqrt(variance), Math.max(1, usual * 0.1));
            return new TrafficChange(now, usual, learned < ENOUGH ? 0 : (now - usual) / deviation);
        }
    }

    public void record(String key, int tokens) {
        record(key, tokens, System.currentTimeMillis() / 1000);
    }

    void record(String key, int tokens, long second) {
        Traffic traffic = keys.computeIfAbsent(key, k -> new Traffic());
        TrafficChange alarm = null;
        synchronized (traffic) {
            if (traffic.second != second) {
                if (traffic.second != 0) {
                    traffic.finishSecond();
                    TrafficChange change = traffic.change();
                    if (change.score() >= 3 && change.now() >= change.usual() * ABUSE_FACTOR) {
                        alarm = change;
                        // Otherwise it is reported every second, and learned as usual
                        Arrays.fill(traffic.latest, traffic.usual);
                    }
                }
                traffic.second = second;
            }
            traffic.tokens += tokens;
        }
        if (alarm != null) {
            try {
                events.publishEvent(new AnomalyEvent(key, alarm));
            } catch (RuntimeException e) {
                logger.error("Could not handle the traffic rise of key {}", key, e); // the check itself must go on
            }
        }
    }

    Set<String> keys() {
        return keys.keySet();
    }

    TrafficChange changeOf(String key) {
        Traffic traffic = keys.get(key);
        if (traffic == null) {
            return new TrafficChange(0, 0, 0);
        }
        synchronized (traffic) {
            return traffic.change();
        }
    }

    /** @return how many seconds with traffic are known, up to ENOUGH */
    int secondsLearned(String key) {
        Traffic traffic = keys.get(key);
        if (traffic == null) {
            return 0;
        }
        synchronized (traffic) {
            return Math.min(traffic.learned, ENOUGH);
        }
    }

    @Scheduled(fixedDelay = 600_000)
    void forgetIdleKeys() {
        forgetIdleKeys(System.currentTimeMillis() / 1000);
    }

    void forgetIdleKeys(long now) {
        keys.values().removeIf(traffic -> {
            synchronized (traffic) {
                return traffic.second < now - FORGET_AFTER_SECONDS;
            }
        });
    }
}
