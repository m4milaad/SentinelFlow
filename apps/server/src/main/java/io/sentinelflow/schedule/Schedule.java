package io.sentinelflow.schedule;

import io.sentinelflow.ratelimit.RateLimitConfig;
import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Limits that replace the normal ones at certain times. Redis holds it in this form, so the names must stay.
 *
 * @param durationMinutes how long a recurring schedule lasts from each time of its cron expression, 1 if not set
 * @param fallbackLimits  saved and returned for older clients, without an effect
 * @param transition      saved and returned for older clients, without an effect
 */
public record Schedule(String name, String keyPattern, ScheduleType type, String cronExpression,
                       Integer durationMinutes, ZoneId timezone, Instant startTime, Instant endTime,
                       RateLimitConfig activeLimits, RateLimitConfig fallbackLimits, TransitionConfig transition,
                       int priority, boolean enabled) {

    Schedule withEnabled(boolean value) {
        return new Schedule(name, keyPattern, type, cronExpression, durationMinutes, timezone, startTime, endTime,
            activeLimits, fallbackLimits, transition, priority, value);
    }

    boolean inForceAt(Instant time) {
        return enabled && (type == ScheduleType.RECURRING ? startedRecently(time)
            : !time.isBefore(startTime) && time.isBefore(endTime));
    }

    private boolean startedRecently(Instant time) {
        ZonedDateTime now = time.atZone(timezone);
        ZonedDateTime start = CronExpression.parse(cronExpression)
            .next(now.minusMinutes(durationMinutes != null ? durationMinutes : 1));
        return start != null && !start.isAfter(now);
    }
}
