package io.sentinelflow.history;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

/** Makes a report about the last full day, week or month at the given hour. */
public record ReportSchedule(String id, String name, Frequency frequency, int hour, String timeZone, Instant nextRunAt) {

    public enum Frequency { DAILY, WEEKLY, MONTHLY }

    /** Weekly runs on Monday, monthly on the 1st. */
    ReportSchedule after(Instant moment) {
        ZoneId zone = ZoneId.of(timeZone);
        LocalDate day = firstDay(moment.atZone(zone).toLocalDate());
        Instant next = day.atTime(hour, 0).atZone(zone).toInstant();
        if (!next.isAfter(moment)) {
            next = nextPeriod(day).atTime(hour, 0).atZone(zone).toInstant();
        }
        return new ReportSchedule(id, name, frequency, hour, timeZone, next);
    }

    Instant periodEnd(Instant runAt) {
        ZoneId zone = ZoneId.of(timeZone);
        return firstDay(runAt.atZone(zone).toLocalDate()).atStartOfDay(zone).toInstant();
    }

    Instant periodStart(Instant runAt) {
        ZoneId zone = ZoneId.of(timeZone);
        LocalDate end = firstDay(runAt.atZone(zone).toLocalDate());
        LocalDate start = switch (frequency) {
            case DAILY -> end.minusDays(1);
            case WEEKLY -> end.minusWeeks(1);
            case MONTHLY -> end.minusMonths(1);
        };
        return start.atStartOfDay(zone).toInstant();
    }

    private LocalDate firstDay(LocalDate day) {
        return switch (frequency) {
            case DAILY -> day;
            case WEEKLY -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTHLY -> day.withDayOfMonth(1);
        };
    }

    private LocalDate nextPeriod(LocalDate day) {
        return switch (frequency) {
            case DAILY -> day.plusDays(1);
            case WEEKLY -> day.plusWeeks(1);
            case MONTHLY -> day.plusMonths(1);
        };
    }
}
