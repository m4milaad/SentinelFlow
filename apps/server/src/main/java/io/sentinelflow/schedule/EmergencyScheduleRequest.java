package io.sentinelflow.schedule;

import io.sentinelflow.platform.web.ApiException;
import org.springframework.http.HttpStatus;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;

/** @param duration in ISO 8601, like PT30M. One hour if not set */
public record EmergencyScheduleRequest(String name, String keyPattern, String duration, Integer capacity,
                                       Integer refillRate, String reason) {

    private static final int PRIORITY = 1000;

    Schedule toSchedule(Instant now) {
        Instant end;
        try {
            end = now.plus(duration == null ? Duration.ofHours(1) : Duration.parse(duration));
        } catch (DateTimeException | ArithmeticException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The duration must look like PT30M or PT1H", e);
        }
        return new ScheduleRequest(null, keyPattern == null ? "*" : keyPattern, ScheduleType.EVENT_DRIVEN, null, null,
            null, now, end, new ScheduleRequest.LimitsConfig(capacity, refillRate, null, null), null, null, PRIORITY)
            .toSchedule(name == null ? "emergency-" + now.toEpochMilli() : name);
    }
}
