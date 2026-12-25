package io.sentinelflow.controller;

import io.sentinelflow.loadtest.LoadTestService;
import io.sentinelflow.loadtest.LoadTestSettings;
import io.sentinelflow.loadtest.LoadTestState;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/load-tests")
@Tag(name = "load-test-controller", description = "Load tests over HTTP, with patterns, timeouts and a stop button")
public class LoadTestController {

    public record SaveSetup(@NotBlank @Size(max = 100) String name, @NotNull @Valid LoadTestSettings settings) {}

    private final LoadTestService loadTests;

    public LoadTestController(LoadTestService loadTests) {
        this.loadTests = loadTests;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Start a load test", description = "Runs in the background. Answers 409 while another one is running.")
    public LoadTestState start(@Valid @RequestBody LoadTestSettings settings) {
        return loadTests.start(settings);
    }

    @GetMapping("/current")
    @Operation(summary = "The running or latest load test", description = "Updated every second. 204 when there was none yet.")
    public ResponseEntity<LoadTestState> current() {
        return loadTests.current().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{id}/stop")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Stop a load test")
    public void stop(@PathVariable("id") String id) {
        loadTests.stop(id);
    }

    @GetMapping("/results")
    @Operation(summary = "The last 30 load tests, newest first")
    public List<LoadTestState> results() {
        return loadTests.results();
    }

    @GetMapping("/setups")
    @Operation(summary = "List the saved test setups")
    public List<LoadTestService.Setup> setups() {
        return loadTests.setups();
    }

    @PostMapping("/setups")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Save a test setup", description = "Replaces the setup with the same name")
    public void saveSetup(@Valid @RequestBody SaveSetup setup) {
        loadTests.saveSetup(new LoadTestService.Setup(setup.name().trim(), setup.settings()));
    }

    @DeleteMapping("/setups")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a saved test setup")
    public void deleteSetup(@RequestParam("name") String name) {
        loadTests.deleteSetup(name);
    }
}
