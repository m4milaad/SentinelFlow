package io.sentinelflow.geo;

import com.jayway.jsonpath.JsonPath;
import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.platform.web.ApiExceptionHandler;
import io.sentinelflow.ratelimit.RateLimiterService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

class CountryRuleControllerTest {

    private static final String RULE =
        "{\"id\":\"eu\",\"name\":\"Europe\",\"complianceZone\":\"GDPR\",\"limits\":{\"capacity\":5,\"refillRate\":1}}";

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new CountryRuleController(
        new CountryRuleService(new InMemorySharedStore(), new ObjectMapper(), mock(RateLimiterService.class))))
        .setControllerAdvice(new ApiExceptionHandler()).build();

    private String call(int status, HttpMethod method, String path, String body) throws Exception {
        var response = mvc.perform(request(method, "/api/ratelimit/geographic" + path).header("CF-IPCountry", "DE")
            .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertEquals(status, response.getStatus(), response.getContentAsString());
        return response.getContentAsString();
    }

    @Test
    void addsListsDetectsAndDeletes() throws Exception {
        call(200, HttpMethod.POST, "/rules", RULE);
        call(200, HttpMethod.POST, "/rules", RULE.replace("\"eu\"", "\"us\"").replace("GDPR", "CCPA"));
        assertEquals(2, (int) JsonPath.read(call(200, HttpMethod.GET, "/rules", ""), "$.length()"));
        assertEquals(2, (int) JsonPath.read(call(200, HttpMethod.GET, "/stats", ""), "$.totalRules"));

        String detected = call(200, HttpMethod.GET, "/detect?sourceIP=8.8.8.8", "");
        assertEquals("DE", JsonPath.read(detected, "$.geoLocation.countryCode"));
        assertEquals("DE", JsonPath.read(detected, "$.detectedHeaders.CF-IPCountry"));
        assertEquals("8.8.8.8", JsonPath.read(detected, "$.sourceIP"));
        assertEquals("Europe", JsonPath.read(detected, "$.ruleNames[0]"));
        assertEquals(1, (int) JsonPath.read(detected, "$.applicableRules"));

        call(200, HttpMethod.DELETE, "/rules/eu", "");
        call(404, HttpMethod.DELETE, "/rules/eu", "");
        call(200, HttpMethod.POST, "/cache/clear", "");
    }

    @Test
    void saysWhatIsWrong() throws Exception {
        assertEquals("A rule needs limits with a capacity, a refill rate and a window of at least 1",
            JsonPath.read(call(400, HttpMethod.POST, "/rules", "{\"name\":\"x\"}"), "$.error"));
        call(400, HttpMethod.POST, "/rules", RULE.replace("GDPR", "MARS"));
        call(400, HttpMethod.POST, "/rules", RULE.replace("\"name\"", "\"validFrom\":\"soon\",\"name\""));
    }
}
