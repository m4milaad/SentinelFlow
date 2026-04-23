package io.sentinelflow.schedule;

import io.sentinelflow.platform.WildcardPatternMatcher;
import io.sentinelflow.platform.storage.SavedMap;
import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.ratelimit.RateLimitConfig;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Knows the schedules of all instances and which of them are in force. */
@Service
public class ScheduleService {

    /** An exact key wins over a pattern, then the higher priority, then the more precise pattern. */
    private static final Comparator<Schedule> STRONGEST_FIRST = Comparator
        .comparing((Schedule schedule) -> schedule.keyPattern().contains("*"))
        .thenComparing(Schedule::priority, Comparator.reverseOrder())
        .thenComparing(schedule -> schedule.keyPattern().length(), Comparator.reverseOrder())
        .thenComparing(Schedule::name);

    private final SavedMap<Schedule> schedules;
    // Chosen ahead of time, because every rate limit check asks
    private volatile List<Schedule> inForce = List.of();

    public ScheduleService(SharedStore store, ObjectMapper json) {
        this.schedules = new SavedMap<>(store, json, "schedules", Schedule.class);
    }

    @Scheduled(fixedRate = 5000)
    public void refresh() {
        schedules.reload();
        choose(Instant.now());
    }

    void choose(Instant now) {
        inForce = schedules.values().values().stream()
            .filter(schedule -> schedule.inForceAt(now)).sorted(STRONGEST_FIRST).toList();
    }

    /** @return the limits a schedule sets for this key right now, or null */
    public RateLimitConfig limitsFor(String key) {
        for (Schedule schedule : inForce) {
            if (WildcardPatternMatcher.matches(key, schedule.keyPattern())) {
                return schedule.activeLimits();
            }
        }
        return null;
    }

    public List<Schedule> list() {
        return schedules.values().values().stream().sorted(Comparator.comparing(Schedule::name)).toList();
    }

    public Optional<Schedule> find(String name) {
        return Optional.ofNullable(schedules.values().get(name));
    }

    public void save(Schedule schedule) {
        schedules.put(schedule.name(), schedule);
        choose(Instant.now());
    }

    /** A paused schedule stays paused. */
    public void replace(Schedule schedule) {
        save(schedule.withEnabled(saved(schedule.name()).enabled()));
    }

    public void setEnabled(String name, boolean enabled) {
        save(saved(name).withEnabled(enabled));
    }

    public void delete(String name) {
        schedules.remove(name);
        choose(Instant.now());
    }

    private Schedule saved(String name) {
        schedules.reload(); // another instance may have changed it
        return find(name).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "There is no schedule with this name"));
    }
}
