package io.sentinelflow.adaptive;

import com.jayway.jsonpath.JsonPath;
import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.platform.web.ApiExceptionHandler;
import io.sentinelflow.ratelimit.ConfigurationResolver;
import io.sentinelflow.ratelimit.RateLimitConfig;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

class AdaptiveControllerTest {

    private final ConfigurationResolver configuration = mock(ConfigurationResolver.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AdaptiveController(new AdaptiveLimits(
        new AdaptiveSettings(false, 300_000, 0.7, 2, 10, 100_000), configuration, new TrafficWatch(event -> { }),
        new InMemorySharedStore(), new ObjectMapper()), null, null, null))
        .setControllerAdvice(new ApiExceptionHandler()).build();

    private String call(int status, HttpMethod method, String path, String body) throws Exception {
        var response = mvc.perform(request(method, "/api/ratelimit/adaptive" + path)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertEquals(status, response.getStatus(), response.getContentAsString());
        return response.getContentAsString();
    }

    @Test
    void setsShowsAndRemovesAManualLimit() throws Exception {
        when(configuration.resolveConfig(anyString())).thenReturn(new RateLimitConfig(100, 10));
        call(200, HttpMethod.POST, "/shop:1/override", "{\"capacity\":5,\"refillRate\":2,\"reason\":\"sale\"}");
        assertEquals("[\"shop:1\"]", call(200, HttpMethod.GET, "/overrides", ""));
        String status = call(200, HttpMethod.GET, "/shop:1/status", "");
        assertEquals("shop:1", JsonPath.read(status, "$.key"));
        assertEquals(5, (int) JsonPath.read(status, "$.currentLimits.capacity"));
        assertEquals("OVERRIDE", JsonPath.read(status, "$.adaptiveStatus.mode"));
        assertEquals(2, (int) JsonPath.read(status, "$.adaptiveStatus.recommendedLimits.refillRate"));

        call(200, HttpMethod.DELETE, "/shop:1/override", "");
        assertEquals("STATIC", JsonPath.read(call(200, HttpMethod.GET, "/shop:1/status", ""), "$.adaptiveStatus.mode"));
    }

    @Test
    void refusesALimitOfNothingOrWithoutAReason() throws Exception {
        call(400, HttpMethod.POST, "/k/override", "{\"capacity\":0,\"refillRate\":2,\"reason\":\"x\"}");
        call(400, HttpMethod.POST, "/k/override", "{\"capacity\":1,\"refillRate\":0,\"reason\":\"x\"}");
        call(400, HttpMethod.POST, "/k/override", "{\"capacity\":1,\"refillRate\":1,\"reason\":\" \"}");
        assertEquals("[]", call(200, HttpMethod.GET, "/overrides", ""));
    }

    @Test
    void showsTheSettings() throws Exception {
        String settings = call(200, HttpMethod.GET, "/config", "");
        assertEquals(false, JsonPath.read(settings, "$.enabled"));
        assertEquals(0.7, JsonPath.read(settings, "$.minConfidenceThreshold"));
        assertEquals(100_000, (int) JsonPath.read(settings, "$.maxCapacity"));
    }
}
