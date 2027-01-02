package io.sentinelflow.controller;

import io.sentinelflow.alerts.AlertService;
import io.sentinelflow.alerts.AlertTarget;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/alerts")
@Tag(name = "alert-controller", description = "Messages to Slack, Discord or any other web address")
public class AlertController {

    public record NewAlert(@NotBlank @Size(max = 100) String name, @NotBlank @Size(max = 2000) String url,
                           @Min(1) @Max(1_000_000) int rejections) {}

    /** @param host the server of the address. The whole address is a secret, so it is never returned */
    public record AlertView(String id, String name, String host, int rejections) {}

    private final AlertService alerts;

    public AlertController(AlertService alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    @Operation(summary = "List where alerts are sent")
    public List<AlertView> list() {
        return alerts.list().stream().map(AlertController::view).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Send alerts to a web address",
               description = "When a key is rejected this often within 5 minutes, an API key expires soon, or Redis is lost")
    public AlertView create(@Valid @RequestBody NewAlert alert) {
        return view(alerts.create(alert.name().trim(), alert.url(), alert.rejections()));
    }

    @PostMapping("/{id}/test")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Send a test message")
    public void test(@PathVariable("id") String id) {
        alerts.sendTest(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Stop sending alerts there")
    public void delete(@PathVariable("id") String id) {
        alerts.delete(id);
    }

    private static AlertView view(AlertTarget target) {
        return new AlertView(target.id(), target.name(), URI.create(target.url()).getHost(), target.rejections());
    }
}
