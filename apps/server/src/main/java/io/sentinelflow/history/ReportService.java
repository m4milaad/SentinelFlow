package io.sentinelflow.history;

import io.sentinelflow.history.ReportSchedule.Frequency;
import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.platform.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Makes traffic reports on a schedule and keeps them for download. */
@Service
public class ReportService {

    public record SavedReport(String id, String name, Instant createdAt, TrafficReport report) {}

    private static final Logger logger = LoggerFactory.getLogger(ReportService.class);
    private static final String SCHEDULES = "report-schedules";
    private static final String REPORTS = "reports";
    private static final int MAX_REPORTS = 100;

    private final SharedStore store;
    private final TrafficHistory history;
    private final ObjectMapper json;

    public ReportService(SharedStore store, TrafficHistory history, ObjectMapper json) {
        this.store = store;
        this.history = history;
        this.json = json;
    }

    public List<ReportSchedule> schedules() {
        return store.entries(SCHEDULES).values().stream().map(value -> json.readValue(value, ReportSchedule.class))
            .sorted(Comparator.comparing(ReportSchedule::nextRunAt)).toList();
    }

    public ReportSchedule addSchedule(String name, Frequency frequency, int hour, String timeZone) {
        try {
            ZoneId.of(timeZone);
        } catch (DateTimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Unknown time zone " + timeZone, e);
        }
        ReportSchedule schedule = new ReportSchedule(UUID.randomUUID().toString(), name, frequency, hour, timeZone, null)
            .after(Instant.now());
        save(schedule);
        return schedule;
    }

    public void deleteSchedule(String id) {
        if (!store.remove(SCHEDULES, id)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "This schedule does not exist any more");
        }
    }

    /** Makes the report of a schedule now, about the last full period. */
    public SavedReport runNow(String id) {
        ReportSchedule schedule = schedules().stream().filter(s -> s.id().equals(id)).findFirst()
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "This schedule does not exist any more"));
        return create(schedule, Instant.now());
    }

    /** Newest first. */
    public List<SavedReport> reports() {
        return store.entries(REPORTS).values().stream().map(value -> json.readValue(value, SavedReport.class))
            .sorted(Comparator.comparing(SavedReport::createdAt).reversed()).toList();
    }

    public void deleteReport(String id) {
        if (!store.remove(REPORTS, id)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "This report does not exist any more");
        }
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 10_000)
    public void runDue() {
        try {
            runDue(Instant.now());
        } catch (RuntimeException e) {
            logger.warn("Scheduled reports not made, trying again: {}", e.getMessage());
        }
    }

    /** After a downtime a missed report is made once, for the period it was planned for. */
    void runDue(Instant now) {
        for (ReportSchedule schedule : schedules()) {
            Instant runAt = schedule.nextRunAt();
            // Only one instance makes each report
            if (runAt.isAfter(now) || !store.tryLock("report:" + schedule.id() + ":" + runAt, Duration.ofMinutes(10))) {
                continue;
            }
            try {
                create(schedule, runAt);
            } catch (ApiException e) {
                logger.warn("Report {} for {} skipped: {}", schedule.name(), runAt, e.getMessage());
            }
            save(schedule.after(now));
        }
    }

    private SavedReport create(ReportSchedule schedule, Instant runAt) {
        TrafficReport report = history.report(schedule.periodStart(runAt), schedule.periodEnd(runAt));
        SavedReport saved = new SavedReport(UUID.randomUUID().toString(), schedule.name(), Instant.now(), report);
        store.put(REPORTS, saved.id(), json.writeValueAsString(saved));
        reports().stream().skip(MAX_REPORTS).forEach(old -> store.remove(REPORTS, old.id()));
        return saved;
    }

    private void save(ReportSchedule schedule) {
        store.put(SCHEDULES, schedule.id(), json.writeValueAsString(schedule));
    }
}
