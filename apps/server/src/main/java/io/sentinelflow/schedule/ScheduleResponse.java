package io.sentinelflow.schedule;

import io.sentinelflow.ratelimit.RateLimitConfig;

import java.time.Instant;

/** @param active whether it is in force right now */
public record ScheduleResponse(String name, String keyPattern, ScheduleType type, String cronExpression,
                               Integer durationMinutes, String timezone, Instant startTime, Instant endTime,
                               boolean active, boolean enabled, int priority, RateLimitConfig limits,
                               RateLimitConfig fallbackLimits, TransitionConfig transition) {

    static ScheduleResponse of(Schedule s, Instant now) {
        return new ScheduleResponse(s.name(), s.keyPattern(), s.type(), s.cronExpression(), s.durationMinutes(),
            s.timezone().getId(), s.startTime(), s.endTime(), s.inForceAt(now), s.enabled(), s.priority(),
            s.activeLimits(), s.fallbackLimits(), s.transition());
    }
}
