package io.sentinelflow.monitoring;

import io.sentinelflow.monitoring.PerformanceComparison.Thresholds;
import io.sentinelflow.platform.storage.SavedMap;
import io.sentinelflow.platform.storage.SharedStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Remembers the results of load tests, so that a pipeline notices when a new version is slower. */
@RestController
@RequestMapping("/api/performance")
@Tag(name = "performance-controller", description = "Compare the results of load tests")
public class PerformanceController {

    private static final int RUNS_PER_TEST = 50;

    /** The newest run first. */
    record Runs(List<PerformanceRun> runs) {
        static final Runs NONE = new Runs(List.of());

        Runs {
            runs = List.copyOf(runs);
        }

        Runs with(PerformanceRun run) {
            return new Runs(Stream.concat(Stream.of(run), runs.stream())
                .sorted(Comparator.comparing(PerformanceRun::timestamp).reversed()).limit(RUNS_PER_TEST).toList());
        }
    }

    private final SavedMap<Runs> tests;

    public PerformanceController(SharedStore store, ObjectMapper json) {
        this.tests = new SavedMap<>(store, json, "performance:runs", Runs.class);
    }

    private Runs runsOf(String test) {
        tests.reload(); // another instance may have stored one
        return tests.values().getOrDefault(test, Runs.NONE);
    }

    private void save(PerformanceRun run) {
        // shortcut: two runs of the same test at the same moment can lose one, lock it if pipelines ever do that
        tests.put(run.testName(), runsOf(run.testName()).with(run));
    }

    private PerformanceComparison compareWithLatest(PerformanceRun run, Thresholds allowed) {
        return PerformanceComparison.of(run, runsOf(run.testName()).runs().stream().findFirst().orElse(null), allowed);
    }

    @PostMapping("/baseline")
    @Operation(summary = "Store the result of a load test", description = "The latest 50 of each test are kept")
    public String store(@Valid @RequestBody PerformanceRun run) {
        save(run);
        return "Performance baseline stored successfully";
    }

    @PostMapping("/regression/analyze")
    @Operation(summary = "Compare a result with the latest stored one", description = "Stores nothing. The thresholds are in percent")
    public PerformanceComparison compare(
            @Valid @RequestBody PerformanceRun run,
            @RequestParam(name = "responseTimeThreshold", defaultValue = "20") double responseTime,
            @RequestParam(name = "throughputThreshold", defaultValue = "15") double throughput,
            @RequestParam(name = "successRateThreshold", defaultValue = "5") double successRate) {
        return compareWithLatest(run, new Thresholds(responseTime, throughput, successRate));
    }

    @PostMapping("/baseline/store-and-analyze")
    @Operation(summary = "Compare a result with the latest stored one, then store it")
    public PerformanceComparison compareAndStore(@Valid @RequestBody PerformanceRun run) {
        PerformanceComparison comparison = compareWithLatest(run, new Thresholds(20, 15, 5));
        save(run);
        return comparison;
    }

    @GetMapping("/baseline/{testName}")
    @Operation(summary = "The latest results of a test, newest first")
    public List<PerformanceRun> latest(@PathVariable("testName") String testName,
                                       @RequestParam(name = "limit", defaultValue = "10") int limit) {
        return runsOf(testName).runs().stream().limit(limit).toList();
    }

    @GetMapping("/trend/{testName}")
    @Operation(summary = "The same as /baseline/{testName}, with 20 results if there is no limit")
    public List<PerformanceRun> trend(@PathVariable("testName") String testName,
                                      @RequestParam(name = "limit", defaultValue = "20") int limit) {
        return latest(testName, limit);
    }

    @GetMapping("/health")
    @Operation(summary = "Always answers. Use /actuator/health to check the server", deprecated = true)
    public String health() {
        return "Performance monitoring service is healthy";
    }
}
