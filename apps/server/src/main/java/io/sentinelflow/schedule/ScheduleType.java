package io.sentinelflow.schedule;

public enum ScheduleType {
    /** Starts at each time of a cron expression. */
    RECURRING,
    /** From a start to an end. */
    ONE_TIME,
    /** Like ONE_TIME. Emergency limits have this type. */
    EVENT_DRIVEN
}
