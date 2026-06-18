package io.sentinelflow.loadtest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/**
 * Benchmark controller for measuring rate limiter performance.
 * Provides endpoints to test throughput under various load conditions.
 */
@RestController
@RequestMapping("/api/benchmark")
@Tag(name = "benchmark-controller", description = "Performance benchmarking and load testing utilities")
public class BenchmarkController {

    private final BenchmarkService benchmarks;

    public BenchmarkController(BenchmarkService benchmarks) {
        this.benchmarks = benchmarks;
    }

    /**
     * Run a performance benchmark of the rate limiter.
     * Tests throughput under specified load conditions.
     */
    @PostMapping("/run")
    @Operation(summary = "Run performance benchmark",
               description = "Executes a performance benchmark with configurable load parameters to measure rate limiter throughput and latency")
    @ApiResponses({
        @ApiResponse(responseCode = "200", 
                    description = "Benchmark completed successfully",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = BenchmarkResponse.class),
                                     examples = @ExampleObject("{\"totalRequests\":1000,\"successCount\":850,\"errorCount\":0,\"durationSeconds\":10.5,\"throughputPerSecond\":95.2,\"successRate\":85.0,\"concurrentThreads\":10,\"requestsPerThread\":100}"))),
        @ApiResponse(responseCode = "400", 
                    description = "Benchmark configuration invalid or benchmark failed")
    })
    public ResponseEntity<BenchmarkResponse> runBenchmark(
            @Parameter(description = "Benchmark configuration parameters", required = true,
                      content = @Content(examples = @ExampleObject("{\"concurrentThreads\":10,\"requestsPerThread\":100,\"durationSeconds\":30,\"keyPrefix\":\"benchmark\",\"tokensPerRequest\":1,\"delayBetweenRequestsMs\":0}")))
            @Valid @RequestBody BenchmarkRequest request) {
        try {
            BenchmarkResponse response = benchmarks.run(request);
            return response.isSuccess() ? ResponseEntity.ok(response) : ResponseEntity.badRequest().body(response);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.badRequest().body(BenchmarkResponse.error("Benchmark interrupted"));
        }
    }

    /**
     * Simple health check endpoint for the benchmark service.
     */
    @GetMapping("/health")
    @Operation(summary = "Benchmark service health check",
               description = "Check if the benchmark service is operational")
    @ApiResponse(responseCode = "200", 
                description = "Benchmark service is healthy")
    public ResponseEntity<String> health() {
        return ResponseEntity.ok("Benchmark service is healthy");
    }
}
