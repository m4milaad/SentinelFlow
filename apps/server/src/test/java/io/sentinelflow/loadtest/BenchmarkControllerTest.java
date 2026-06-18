package io.sentinelflow.loadtest;

import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.security.SecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BenchmarkController.class)
@Import({BenchmarkService.class, SecurityConfiguration.class})
class BenchmarkControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private RateLimiterService rateLimiterService;

    private ResultActions run(String body) throws Exception {
        return mockMvc.perform(post("/api/benchmark/run").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void theHealthCheckAnswersWithItsFixedText() throws Exception {
        mockMvc.perform(get("/api/benchmark/health"))
            .andExpect(status().isOk())
            .andExpect(content().string("Benchmark service is healthy"));
    }

    @Test
    void aRunReportsWhatItDid() throws Exception {
        when(rateLimiterService.isAllowed(anyString(), anyInt())).thenReturn(true);

        String body = run("""
            {"concurrentThreads": 2, "requestsPerThread": 10, "durationSeconds": 5, "tokensPerRequest": 1,
             "delayBetweenRequestsMs": 20}""")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(10))
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.errorMessage").value((Object) null))
            .andExpect(jsonPath("$.totalRequests").value(20))
            .andExpect(jsonPath("$.successfulRequests").value(20))
            .andExpect(jsonPath("$.errorRequests").value(0))
            .andExpect(jsonPath("$.successRate").value(100.0))
            .andExpect(jsonPath("$.concurrentThreads").value(2))
            .andExpect(jsonPath("$.requestsPerThread").value(10))
            .andReturn().getResponse().getContentAsString();

        BenchmarkResponse response = objectMapper.readValue(body, BenchmarkResponse.class);
        assertTrue(response.getDurationSeconds() >= 0.2, "the delays count: " + response.getDurationSeconds());
        assertEquals(20 / response.getDurationSeconds(), response.getThroughputPerSecond(), 1e-9);
        assertTrue(response.meetsPerformanceTarget(1.0));
    }

    @Test
    void whatIsLeftOutHasItsUsualValue() throws Exception {
        when(rateLimiterService.isAllowed("benchmark:0", 1)).thenReturn(true);

        run("{\"concurrentThreads\": 1, \"requestsPerThread\": 3}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.successfulRequests").value(3));
    }

    @ParameterizedTest
    @CsvSource({"-1, 10, 5, 1", "101, 10, 5, 1", "1, 0, 5, 1", "1, 10, 301, 1", "1, 10, 5, 0"})
    void aRunThatMakesNoSenseIsAClientError(int threads, long requests, int seconds, int tokens) throws Exception {
        run(objectMapper.writeValueAsString(new BenchmarkRequest(threads, requests, seconds, tokens)))
            .andExpect(status().isBadRequest());
    }

    @Test
    void aRunThatTimedOutIsAnsweredWith400() throws Exception {
        BenchmarkService service = mock(BenchmarkService.class);
        var request = new BenchmarkRequest();
        when(service.run(request)).thenReturn(BenchmarkResponse.error("Benchmark timed out"));

        var answer = new BenchmarkController(service).runBenchmark(request);

        assertEquals(400, answer.getStatusCode().value());
        assertEquals("Benchmark timed out", answer.getBody().getErrorMessage());
    }

    @Test
    void anInterruptedRunIsAnsweredWith400AndStaysInterrupted() {
        var controller = new BenchmarkController(new BenchmarkService(rateLimiterService));
        Thread.currentThread().interrupt();

        var answer = controller.runBenchmark(new BenchmarkRequest());

        assertTrue(Thread.interrupted()); // also clears it for the next test
        assertEquals(400, answer.getStatusCode().value());
        assertEquals("Benchmark interrupted", answer.getBody().getErrorMessage());
    }
}
