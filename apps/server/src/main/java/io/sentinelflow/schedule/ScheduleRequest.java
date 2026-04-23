package io.sentinelflow.schedule;

import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.RateLimitConfig;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.support.CronExpression;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;

/** A schedule as sent by a client. The messages never repeat what was sent. */
public record ScheduleRequest(String name, String keyPattern, ScheduleType type, String cronExpression,
                              Integer durationMinutes, String timezone, Instant startTime, Instant endTime,
                              LimitsConfig limits, LimitsConfig fallbackLimits, TransitionConfig transition,
                              Integer priority) {

    public record LimitsConfig(Integer capacity, Integer refillRate, String algorithm, Integer windowSeconds) {

        RateLimitConfig toConfig() {
            check(capacity != null && refillRate != null && capacity >= 0 && refillRate >= 0,
                "Limits need a capacity and a refill rate of 0 or more");
            check(windowSeconds == null || windowSeconds > 0, "The window must be at least 1 second");
            try {
                return new RateLimitConfig(capacity, refillRate, 60_000, algorithm == null
                    ? RateLimitAlgorithm.TOKEN_BUCKET : RateLimitAlgorithm.valueOf(algorithm.toUpperCase(Locale.ROOT)),
                    false, windowSeconds);
            } catch (IllegalArgumentException e) {
                throw invalid("This algorithm does not exist", e);
            }
        }
    }

    Schedule toSchedule(String savedAs) {
        check(savedAs != null && !savedAs.isBlank(), "A schedule needs a name");
        check(keyPattern != null && !keyPattern.isBlank(), "A schedule needs a key or a pattern");
        check(type != null, "A schedule needs a type: RECURRING, ONE_TIME or EVENT_DRIVEN");
        check(limits != null, "A schedule needs limits");
        if (type == ScheduleType.RECURRING) {
            check(durationMinutes == null || durationMinutes > 0, "The duration must be at least 1 minute");
            checkCron();
        } else {
            check(startTime != null && endTime != null && endTime.isAfter(startTime),
                "A schedule needs a start and a later end");
        }
        return new Schedule(savedAs, keyPattern, type, cronExpression, durationMinutes, zone(), startTime, endTime,
            limits.toConfig(), fallbackLimits == null ? null : fallbackLimits.toConfig(), transition,
            priority == null ? 0 : priority, true);
    }

    private void checkCron() {
        check(cronExpression != null, "A recurring schedule needs a cron expression");
        try {
            CronExpression.parse(cronExpression);
        } catch (IllegalArgumentException e) {
            throw invalid("The cron expression needs 6 valid fields: second, minute, hour, day, month, day of week", e);
        }
    }

    private ZoneId zone() {
        try {
            return ZoneId.of(timezone == null ? "UTC" : timezone);
        } catch (DateTimeException e) {
            throw invalid("This time zone does not exist", e);
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw invalid(message, null);
        }
    }

    private static ApiException invalid(String message, Exception cause) {
        return new ApiException(HttpStatus.BAD_REQUEST, message, cause);
    }
}
