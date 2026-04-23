package io.sentinelflow.schedule;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/ratelimit/schedule")
@Tag(name = "Rate Limit Scheduling", description = "Limits that only apply at certain times")
public class ScheduleController {

    private final ScheduleService schedules;

    public ScheduleController(ScheduleService schedules) {
        this.schedules = schedules;
    }

    @GetMapping
    @Operation(summary = "List all schedules")
    public List<ScheduleResponse> list() {
        Instant now = Instant.now();
        return schedules.list().stream().map(schedule -> ScheduleResponse.of(schedule, now)).toList();
    }

    @GetMapping("/{name}")
    @Operation(summary = "Get one schedule")
    public ResponseEntity<ScheduleResponse> get(@PathVariable("name") String name) {
        return ResponseEntity.of(schedules.find(name).map(schedule -> ScheduleResponse.of(schedule, Instant.now())));
    }

    @PostMapping
    @Operation(summary = "Add a schedule",
               description = "RECURRING starts at each time of its cron expression and lasts durationMinutes. "
                   + "ONE_TIME and EVENT_DRIVEN last from startTime to endTime. An existing schedule with this name is replaced.")
    public String create(@RequestBody ScheduleRequest request) {
        schedules.save(request.toSchedule(request.name()));
        return "Schedule created successfully";
    }

    @PostMapping("/emergency")
    @Operation(summary = "Set a limit right now, for a limited time",
               description = "Comes before schedules with a priority below 1000. Only a schedule for one exact key wins over its pattern.")
    public String createEmergency(@RequestBody EmergencyScheduleRequest request) {
        schedules.save(request.toSchedule(Instant.now()));
        return "Emergency schedule created successfully";
    }

    @PutMapping("/{name}")
    @Operation(summary = "Change a schedule", description = "The name stays, and a paused schedule stays paused")
    public String update(@PathVariable("name") String name, @RequestBody ScheduleRequest request) {
        schedules.replace(request.toSchedule(name));
        return "Schedule updated successfully";
    }

    @DeleteMapping("/{name}")
    @Operation(summary = "Delete a schedule")
    public String delete(@PathVariable("name") String name) {
        schedules.delete(name);
        return "Schedule deleted successfully";
    }

    @PostMapping("/{name}/activate")
    @Operation(summary = "Resume a paused schedule")
    public String activate(@PathVariable("name") String name) {
        schedules.setEnabled(name, true);
        return "Schedule activated successfully";
    }

    @PostMapping("/{name}/deactivate")
    @Operation(summary = "Pause a schedule without deleting it")
    public String deactivate(@PathVariable("name") String name) {
        schedules.setEnabled(name, false);
        return "Schedule deactivated successfully";
    }
}
