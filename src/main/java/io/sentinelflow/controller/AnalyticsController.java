package io.sentinelflow.controller;

import io.sentinelflow.history.ReportSchedule;
import io.sentinelflow.history.ReportService;
import io.sentinelflow.history.ReportService.SavedReport;
import io.sentinelflow.history.TrafficHistory;
import io.sentinelflow.history.TrafficReport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/analytics")
@Tag(name = "analytics-controller", description = "Traffic of the last 70 days and scheduled reports")
public class AnalyticsController {

    public record NewSchedule(@NotBlank @Size(max = 100) String name, @NotNull ReportSchedule.Frequency frequency,
                              @Min(0) @Max(23) int hour, @NotBlank String timeZone) {}

    private final TrafficHistory history;
    private final ReportService reports;

    public AnalyticsController(TrafficHistory history, ReportService reports) {
        this.history = history;
        this.reports = reports;
    }

    @GetMapping("/report")
    @Operation(summary = "Traffic in a period", description = "Counts the checks of callers. Load tests are left out.")
    public TrafficReport report(@RequestParam("from") Instant from, @RequestParam("to") Instant to) {
        return history.report(from, to);
    }

    @GetMapping("/schedules")
    @Operation(summary = "List the report schedules")
    public List<ReportSchedule> schedules() {
        return reports.schedules();
    }

    @PostMapping("/schedules")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Make a report every day, week or month")
    public ReportSchedule addSchedule(@Valid @RequestBody NewSchedule schedule) {
        return reports.addSchedule(schedule.name().trim(), schedule.frequency(), schedule.hour(), schedule.timeZone());
    }

    @PostMapping("/schedules/{id}/run")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Make the report of a schedule now", description = "Covers the last full day, week or month")
    public SavedReport run(@PathVariable("id") String id) {
        return reports.runNow(id);
    }

    @DeleteMapping("/schedules/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a report schedule", description = "Reports it already made stay")
    public void deleteSchedule(@PathVariable("id") String id) {
        reports.deleteSchedule(id);
    }

    @GetMapping("/reports")
    @Operation(summary = "The last 100 scheduled reports, newest first")
    public List<SavedReport> reports() {
        return reports.reports();
    }

    @DeleteMapping("/reports/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a report")
    public void deleteReport(@PathVariable("id") String id) {
        reports.deleteReport(id);
    }
}
