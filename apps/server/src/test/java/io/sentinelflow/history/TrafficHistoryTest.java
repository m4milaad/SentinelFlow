package io.sentinelflow.history;

import io.sentinelflow.history.ReportSchedule.Frequency;
import io.sentinelflow.history.TrafficReport.Point;
import io.sentinelflow.history.TrafficReport.Totals;
import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.platform.web.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrafficHistoryTest {

    private static final Instant NOON = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS);

    private Instant now = NOON;
    private boolean putFails;
    private final InMemorySharedStore store = new InMemorySharedStore() {
        @Override
        public synchronized void put(String hash, String field, String value) {
            if (putFails) {
                throw new QueryTimeoutException("down");
            }
            super.put(hash, field, value);
        }
    };
    private final TrafficHistory history = new TrafficHistory(store, new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    });

    private void record(String key, String apiKeyId, int allowed, int rejected) {
        for (int i = 0; i < allowed + rejected; i++) {
            history.record(key, "TOKEN_BUCKET", apiKeyId, i < allowed, 2_000_000);
        }
        history.flush();
    }

    @Test
    void countsPerPeriodKeyAndApiKey() {
        record("old:key", "p1", 5, 0);
        now = NOON.plus(Duration.ofMinutes(90));
        record("user:1", "p1", 3, 1);
        record("user:2", null, 1, 1);

        now = now.plusSeconds(30);
        TrafficReport report = history.report(now.minus(Duration.ofHours(1)), now);
        assertEquals(new Totals(4, 2), report.totals());
        assertEquals(new Totals(5, 0), report.previous());
        assertEquals(4, report.points().stream().mapToLong(Point::allowed).sum());
        assertEquals(2.0, report.algorithms().getFirst().averageMs());
        assertEquals(List.of("user:1", "user:2"), report.keys().stream().map(TrafficReport.KeyTotals::key).toList());

        assertEquals(new Totals(8, 1), history.apiKeyTotals(List.of("p1")).get("p1"));
        assertEquals(8, history.apiKeyUsage("p1").stream().mapToLong(Point::allowed).sum());
    }

    @Test
    void aFailedWriteIsRepeatedWithoutCountingTwice() {
        putFails = true;
        record("user:1", "p1", 3, 1);
        putFails = false;
        history.flush();
        now = now.plusSeconds(10);
        assertEquals(new Totals(3, 1), history.report(now.minus(Duration.ofMinutes(5)), now).totals());
        assertEquals(NOON.toString(), history.apiKeysLastUsed().get("p1"));
    }

    @Test
    void longPeriodsAddUpToTheSameTotal() {
        now = NOON.minus(Duration.ofDays(40));
        record("a", null, 7, 0);
        now = NOON.minus(Duration.ofDays(1));
        record("a", null, 2, 0);
        now = NOON.plusSeconds(1);
        TrafficReport report = history.report(now.minus(Duration.ofDays(60)), now);
        assertEquals(9, report.totals().allowed());
        assertEquals(9, report.points().stream().mapToLong(Point::allowed).sum());
        assertTrue(report.points().size() <= 75);
        assertNull(report.previous());
    }

    @Test
    void periodsOfHalfHourTimeZonesAreExact() {
        Instant midnightInIndia = NOON.minus(Duration.ofDays(10)).plus(Duration.ofMinutes(30));
        now = midnightInIndia.minusSeconds(60);
        record("a", null, 5, 0);
        now = midnightInIndia;
        record("a", null, 2, 0);
        now = NOON;
        TrafficReport report = history.report(midnightInIndia, midnightInIndia.plus(Duration.ofDays(7)));
        assertEquals(midnightInIndia, report.from());
        assertEquals(2, report.totals().allowed());
    }

    @Test
    void refusesPeriodsWithoutData() {
        assertThrows(ApiException.class, () -> history.report(now, now.minusSeconds(60)));
        assertThrows(ApiException.class, () -> history.report(now.plusSeconds(60), now.plusSeconds(120)));
        assertThrows(ApiException.class, () -> history.report(now.minus(Duration.ofDays(80)), now));
    }

    @Test
    void manyKeysAreCountedTogether() {
        for (int i = 0; i < 700; i++) {
            history.record("k" + i, "TOKEN_BUCKET", null, true, 1000);
        }
        history.flush();
        now = now.plusSeconds(10);
        TrafficReport report = history.report(now.minus(Duration.ofMinutes(5)), now);
        assertNull(report.keys().getFirst().key());
        assertEquals(200, report.keys().getFirst().allowed());
        assertEquals(700, report.totals().allowed());
    }

    @Test
    void schedulesCoverTheLastFullPeriod() {
        ReportSchedule weekly = new ReportSchedule("1", "Weekly", Frequency.WEEKLY, 8, "Europe/Berlin", null);
        // A Wednesday. Clocks go forward on Sunday 29 March 2026.
        ReportSchedule next = weekly.after(Instant.parse("2026-03-25T12:00:00Z"));
        assertEquals(Instant.parse("2026-03-30T06:00:00Z"), next.nextRunAt());
        assertEquals(Instant.parse("2026-03-22T23:00:00Z"), next.periodStart(next.nextRunAt()));
        assertEquals(Instant.parse("2026-03-29T22:00:00Z"), next.periodEnd(next.nextRunAt()));
        assertEquals(Instant.parse("2026-04-06T06:00:00Z"), next.after(next.nextRunAt()).nextRunAt());

        ReportSchedule monthly = new ReportSchedule("2", "Monthly", Frequency.MONTHLY, 0, "UTC", null)
            .after(Instant.parse("2026-01-31T10:00:00Z"));
        assertEquals(Instant.parse("2026-02-01T00:00:00Z"), monthly.nextRunAt());
        assertEquals(Instant.parse("2026-01-01T00:00:00Z"), monthly.periodStart(monthly.nextRunAt()));
    }

    @Test
    void aDueReportIsMadeOnceAndPlannedAgain() {
        TrafficHistory realTime = new TrafficHistory(store);
        ReportService reports = new ReportService(store, realTime, new ObjectMapper());
        ReportSchedule schedule = reports.addSchedule("Daily", Frequency.DAILY, 0, "UTC");
        reports.runDue(Instant.now());
        assertEquals(0, reports.reports().size());

        // Planned for two days ago: the server was down
        ReportSchedule missed = new ReportSchedule(schedule.id(), "Daily", Frequency.DAILY, 0, "UTC",
            schedule.nextRunAt().minus(Duration.ofDays(2)));
        store.put("report-schedules", schedule.id(), new ObjectMapper().writeValueAsString(missed));
        reports.runDue(Instant.now());
        reports.runDue(Instant.now());
        assertEquals(1, reports.reports().size());
        assertEquals(missed.nextRunAt(), reports.reports().getFirst().report().to());
        assertTrue(reports.schedules().getFirst().nextRunAt().isAfter(Instant.now()));
    }
}
