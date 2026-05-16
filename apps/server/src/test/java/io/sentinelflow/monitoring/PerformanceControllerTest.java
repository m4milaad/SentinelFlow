package io.sentinelflow.monitoring;

import com.jayway.jsonpath.JsonPath;
import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.platform.web.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

class PerformanceControllerTest {

    private final InMemorySharedStore store = new InMemorySharedStore();
    private final MockMvc mvc = instance();

    private MockMvc instance() {
        return MockMvcBuilders.standaloneSetup(new PerformanceController(store, new ObjectMapper()))
            .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static String run(String time, double response, double throughput, double success) {
        return """
            {"testName": "nightly", "timestamp": %s, "averageResponseTime": %s, "maxResponseTime": 90,
             "throughputPerSecond": %s, "successRate": %s, "commitHash": "abc"}
            """.formatted(time == null ? null : '"' + time + '"', response, throughput, success);
    }

    private static String call(MockMvc on, int status, HttpMethod method, String path, String body) throws Exception {
        var response = on.perform(request(method, "/api/performance" + path)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertEquals(status, response.getStatus(), response.getContentAsString());
        return response.getContentAsString();
    }

    private String post(String path, String body) throws Exception {
        return call(mvc, 200, HttpMethod.POST, path, body);
    }

    @Test
    void comparesWithTheLatestRunOfAnyInstance() throws Exception {
        String first = post("/baseline/store-and-analyze", run("2027-01-01T10:00:00", 100, 1000, 100));
        assertEquals(false, JsonPath.read(first, "$.hasRegression"));
        assertEquals("NONE", JsonPath.read(first, "$.regressionSeverity"));
        assertNull(JsonPath.read(first, "$.previousBaseline"));
        post("/baseline", run("2027-01-01T09:00:00", 1, 1, 1)); // stored late, but older

        String slower = call(instance(), 200, HttpMethod.POST, "/regression/analyze", run(null, 130, 900, 99));
        assertEquals(true, JsonPath.read(slower, "$.hasRegression"));
        assertEquals(List.of("Response time changed by +30.0%, from 100.00 to 130.00 ms"),
            JsonPath.read(slower, "$.regressionDetails"));
        assertEquals("abc", JsonPath.read(slower, "$.previousBaseline.commitHash"));
        assertEquals(20.0, JsonPath.read(slower, "$.thresholds.responseTimeThreshold"));
        assertEquals(2, (int) JsonPath.read(call(mvc, 200, HttpMethod.GET, "/trend/nightly", ""), "$.length()"),
            "comparing stores nothing");
    }

    @ParameterizedTest
    @CsvSource({
        "120, 850, 95, 0, NONE", "50, 5000, 100, 0, NONE", "125, 1000, 100, 1, MINOR", "135, 1000, 100, 1, MODERATE",
        "150, 1000, 100, 1, MAJOR", "160, 1000, 100, 1, CRITICAL", "100, 800, 100, 1, MINOR", "100, 1000, 94, 1, MINOR",
        "121, 840, 50, 3, CRITICAL"
    })
    void theWorstValueSetsTheSeverity(double response, double throughput, double success, int details, String severity)
            throws Exception {
        post("/baseline", run(null, 100, 1000, 100));
        String result = post("/regression/analyze", run(null, response, throughput, success));
        assertEquals(severity, JsonPath.read(result, "$.regressionSeverity"));
        assertEquals(details, (int) JsonPath.read(result, "$.regressionDetails.length()"));
    }

    @Test
    void thresholdsCanBeChangedAndZeroIsNoReasonToFail() throws Exception {
        post("/baseline", run(null, 100, 0, 0));
        assertEquals(false, JsonPath.read(
            post("/regression/analyze?responseTimeThreshold=50", run(null, 140, 10, 10)), "$.hasRegression"));
        assertEquals("CRITICAL", JsonPath.read(
            post("/regression/analyze?responseTimeThreshold=0", run(null, 101, 10, 10)), "$.regressionSeverity"));
    }

    @Test
    void keepsTheLatest50NewestFirst() throws Exception {
        for (int minute = 0; minute < 55; minute++) {
            post("/baseline", run("2027-01-01T10:%02d:00Z".formatted(minute), minute, 1, 1));
        }
        String all = call(mvc, 200, HttpMethod.GET, "/baseline/nightly?limit=100", "");
        assertEquals(50, (int) JsonPath.read(all, "$.length()"));
        assertEquals("2027-01-01T10:54:00", JsonPath.read(all, "$[0].timestamp"));
        assertEquals(10, (int) JsonPath.read(call(mvc, 200, HttpMethod.GET, "/baseline/nightly", ""), "$.length()"));
        assertEquals("[]", call(mvc, 200, HttpMethod.GET, "/trend/unknown", ""));
    }

    @Test
    void refusesAnIncompleteRun() throws Exception {
        call(mvc, 400, HttpMethod.POST, "/baseline", "{\"testName\": \"nightly\", \"averageResponseTime\": 1}");
        call(mvc, 400, HttpMethod.POST, "/baseline", run(null, -1, 1, 1));
        call(mvc, 400, HttpMethod.GET, "/trend/nightly?limit=-1", "");
        assertEquals("[]", call(mvc, 200, HttpMethod.GET, "/trend/nightly", ""));
    }
}
