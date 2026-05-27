package io.sentinelflow.alerts;

import io.sentinelflow.alerts.AlertSender.AlertException;
import io.sentinelflow.history.TrafficHistory;
import io.sentinelflow.monitoring.MetricsService;
import io.sentinelflow.platform.storage.SavedMap;
import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.security.ApiKey;
import io.sentinelflow.security.ApiKeyRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Tells people about keys that keep hitting their limit, API keys that are about to expire, and a lost Redis. */
@Service
public class AlertService {

    private static final Logger logger = LoggerFactory.getLogger(AlertService.class);
    private static final int MAX_TARGETS = 20;
    private static final int MINUTES = 5;
    private static final int LISTED_KEYS = 5;
    private static final Duration REPEAT_KEY_AFTER = Duration.ofHours(1);
    private static final Duration PAUSE_AFTER_FAILURE = Duration.ofMinutes(5);

    private final SharedStore store;
    private final SavedMap<AlertTarget> targets;
    private final AlertSender sender;
    private final TrafficHistory history;
    private final ApiKeyRegistry apiKeys;
    private final MetricsService metrics;
    private final Map<String, Instant> pausedUntil = new HashMap<>();
    private boolean redisWasConnected;
    private int checksWithoutRedis;

    public AlertService(SharedStore store, ObjectMapper json, AlertSender sender, TrafficHistory history,
                        ApiKeyRegistry apiKeys, MetricsService metrics) {
        this.store = store;
        this.targets = new SavedMap<>(store, json, "alert-targets", AlertTarget.class);
        this.sender = sender;
        this.history = history;
        this.apiKeys = apiKeys;
        this.metrics = metrics;
    }

    public List<AlertTarget> list() {
        targets.reload();
        return targets.values().values().stream().sorted(Comparator.comparing(AlertTarget::name)).toList();
    }

    public AlertTarget create(String name, String url, int rejections) {
        if (list().size() >= MAX_TARGETS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "There are " + MAX_TARGETS + " alerts already");
        }
        try {
            sender.check(url);
        } catch (AlertException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
        AlertTarget target = new AlertTarget(UUID.randomUUID().toString(), name, url.trim(), rejections);
        targets.put(target.id(), target);
        return target;
    }

    public void delete(String id) {
        if (!targets.remove(id)) {
            throw notFound();
        }
    }

    public void sendTest(String id) {
        AlertTarget target = list().stream().filter(t -> t.id().equals(id)).findFirst()
            .orElseThrow(AlertService::notFound);
        try {
            sender.send(target.url(), "test", "SentinelFlow: this is a test. Alerts arrive here.");
        } catch (AlertException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, e.getMessage(), e);
        }
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    public void check() {
        check(Instant.now());
    }

    synchronized void check(Instant now) {
        targets.reload();
        checkRedis();
        if (targets.values().isEmpty()) {
            return;
        }
        try {
            Map<String, Long> rejected = history.rejectedByKey(MINUTES);
            for (AlertTarget target : targets.values().values()) {
                Instant pause = pausedUntil.get(target.id());
                if (pause == null || !now.isBefore(pause)) {
                    checkKeys(target, rejected, now);
                    checkApiKeys(target, now);
                }
            }
        } catch (DataAccessException e) {
            logger.debug("Alerts not checked, trying again: {}", e.getMessage());
        }
    }

    /** Every instance tells on its own, because without Redis they do not know of each other. */
    private void checkRedis() {
        if (metrics.isRedisConnected()) {
            if (checksWithoutRedis >= 2) {
                sendToAll("redis-connected", "SentinelFlow: a server reaches Redis again.");
            }
            redisWasConnected = true;
            checksWithoutRedis = 0;
        } else if (redisWasConnected && ++checksWithoutRedis == 2) { // one failed check can be a hiccup
            sendToAll("redis-lost", "SentinelFlow: a server cannot reach Redis. "
                + "Until it is back, limits follow your setting for a Redis failure.");
        }
    }

    private void sendToAll(String event, String text) {
        targets.values().values().forEach(target -> send(target, event, text));
    }

    private void checkKeys(AlertTarget target, Map<String, Long> rejected, Instant now) {
        List<String> locks = new ArrayList<>();
        List<String> keys = rejected.entrySet().stream()
            .filter(entry -> entry.getValue() >= target.rejections())
            .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
            .filter(entry -> claim(target, "key:" + entry.getKey(), REPEAT_KEY_AFTER, locks))
            .map(entry -> quoted(entry.getKey()) + " " + entry.getValue() + " times").toList();
        if (!keys.isEmpty()) {
            String more = keys.size() > LISTED_KEYS ? " and " + (keys.size() - LISTED_KEYS) + " more" : "";
            sendClaimed(target, "limit-reached", "SentinelFlow: rejected in the last " + MINUTES + " minutes: "
                + keys.stream().limit(LISTED_KEYS).collect(Collectors.joining(", ")) + more + ".", locks, now);
        }
    }

    /** A week before, and once more on the last day. */
    private void checkApiKeys(AlertTarget target, Instant now) {
        for (ApiKey key : apiKeys.list()) {
            if (!key.enabled() || key.expiresAt() == null || !key.expiresAt().isAfter(now)) {
                continue;
            }
            Duration left = Duration.between(now, key.expiresAt());
            if (left.compareTo(Duration.ofDays(7)) > 0) {
                continue;
            }
            boolean lastDay = left.compareTo(Duration.ofDays(1)) <= 0;
            List<String> locks = new ArrayList<>();
            if (claim(target, "api-key:" + key.id() + (lastDay ? ":day" : ":week"), Duration.ofDays(8), locks)) {
                sendClaimed(target, "api-key-expires", "SentinelFlow: the API key " + quoted(key.name())
                    + " stops working on " + key.expiresAt().atOffset(ZoneOffset.UTC).toLocalDate()
                    + " (UTC).", locks, now);
            }
        }
    }

    /** Only one instance sends each alert, and only once in the given time. */
    private boolean claim(AlertTarget target, String what, Duration time, List<String> locks) {
        String lock = "alert:" + target.id() + ":" + what;
        boolean claimed = store.tryLock(lock, time);
        if (claimed) {
            locks.add(lock);
        }
        return claimed;
    }

    private void sendClaimed(AlertTarget target, String event, String text, List<String> locks, Instant now) {
        if (!send(target, event, text)) {
            pausedUntil.put(target.id(), now.plus(PAUSE_AFTER_FAILURE));
            locks.forEach(store::unlock);
        }
    }

    private boolean send(AlertTarget target, String event, String text) {
        try {
            sender.send(target.url(), event, text);
            return true;
        } catch (AlertException e) {
            logger.warn("Alert {} not sent to {}: {}", event, target.name(), e.getMessage());
            return false;
        }
    }

    /** As code, so chats show it as it is and make no links or mentions of it. */
    private static String quoted(String name) {
        String plain = name.replaceAll("[`\\p{Cntrl}]", "");
        return "`" + (plain.length() > 100 ? plain.substring(0, 100) + "…" : plain) + "`";
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "This alert does not exist any more");
    }
}
