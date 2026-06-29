package io.sentinelflow.integration;

import com.jayway.jsonpath.JsonPath;
import io.sentinelflow.history.AccessLog;
import io.sentinelflow.history.TrafficHistory;
import io.sentinelflow.security.abuse.BlockedKeyStore;
import io.sentinelflow.security.admin.AdminPrincipal;
import io.sentinelflow.security.admin.AdminRole;
import io.sentinelflow.security.admin.AdminTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** API keys, access log, history and load tests through their endpoints, with a real port for the load tests. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class ManagementFeaturesTest {

    private static final String SETTINGS = """
        {"keyPrefix":"%s","rate":%d,"seconds":%d,"clients":4,"tokens":1,"pattern":"%s","timeoutMs":2000,
         "algorithm":%s,"headers":{"X-Demo":"1"}}""";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AdminTokenService tokenService;
    @Autowired
    private AccessLog accessLog;
    @Autowired
    private TrafficHistory history;
    @Autowired
    private BlockedKeyStore blockedKeys;

    private MockHttpServletResponse call(HttpMethod method, String path, String body, AdminRole role) throws Exception {
        return mockMvc.perform(request(method, path).contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + tokenService.issueToken(new AdminPrincipal("someone", Set.of(role), null)))
            .content(body != null ? body : "")).andReturn().getResponse();
    }

    private String ok(HttpMethod method, String path, String body) throws Exception {
        MockHttpServletResponse response = call(method, path, body, AdminRole.OPERATOR);
        assertTrue(response.getStatus() < 300, response.getStatus() + " " + response.getContentAsString());
        return response.getContentAsString();
    }

    private int check(String key, String apiKey) throws Exception {
        return mockMvc.perform(request(HttpMethod.POST, "/api/ratelimit/check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"%s\",\"tokens\":1,\"apiKey\":\"%s\"}".formatted(key, apiKey)))
            .andReturn().getResponse().getStatus();
    }

    private String waitForEnd() throws Exception {
        for (int i = 0; i < 100; i++) {
            String state = ok(HttpMethod.GET, "/api/load-tests/current", null);
            if (!JsonPath.read(state, "$.status").equals("RUNNING")) {
                return state;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The load test did not end");
    }

    @Test
    void apiKeyLifeCycleWithLogAndUsage() throws Exception {
        assertEquals(403, call(HttpMethod.POST, "/admin/api-keys", "{\"name\":\"x\"}", AdminRole.VIEWER).getStatus());
        assertEquals(400, call(HttpMethod.POST, "/admin/api-keys", "{\"name\":\" \"}", AdminRole.OPERATOR).getStatus());

        String created = ok(HttpMethod.POST, "/admin/api-keys", "{\"name\":\"Shop\"}");
        String id = JsonPath.read(created, "$.id");
        String secret = JsonPath.read(created, "$.secret");
        assertEquals(200, check("life", secret));

        String regenerated = ok(HttpMethod.POST, "/admin/api-keys/" + id + "/regenerate", null);
        assertEquals(401, check("life", secret));
        String newSecret = JsonPath.read(regenerated, "$.secret");
        ok(HttpMethod.PATCH, "/admin/api-keys/" + id, "{\"enabled\":false}");
        assertEquals(401, check("life", newSecret));
        ok(HttpMethod.PATCH, "/admin/api-keys/" + id, "{\"enabled\":true}");
        assertEquals(200, check("life", newSecret));

        accessLog.flush();
        history.flush();
        String keys = ok(HttpMethod.GET, "/admin/api-keys", null);
        assertFalse(keys.contains(newSecret));
        assertEquals(List.of(2), JsonPath.read(keys, "$[?(@.id == '" + id + "')].usage.allowed"));
        String log = ok(HttpMethod.GET, "/admin/access-log?key=life", null);
        assertEquals(List.of(200, 401, 401, 200), JsonPath.read(log, "$[*].status"));
        assertFalse(log.contains(secret));
        assertEquals(1, JsonPath.<List<Object>>read(
            ok(HttpMethod.GET, "/admin/access-log?key=life&status=200&limit=1&apiKeyId=" + id, null), "$").size());

        ok(HttpMethod.DELETE, "/admin/api-keys/" + id, null);
        assertEquals(401, check("life", newSecret));
        assertEquals(404, call(HttpMethod.DELETE, "/admin/api-keys/" + id, null, AdminRole.OPERATOR).getStatus());
    }

    @Test
    void anApiKeyOnlyWorksForItsOwnRateLimitKeys() throws Exception {
        String created = ok(HttpMethod.POST, "/admin/api-keys", "{\"name\":\"Shop\",\"patterns\":[\"shop:*\"]}");
        String id = JsonPath.read(created, "$.id");
        String secret = JsonPath.read(created, "$.secret");

        assertEquals(200, check("shop:1", secret));
        assertEquals(403, check("bank:1", secret));
        String composite = """
            {"key":"shop:1","apiKey":"%s","compositeConfig":{"combinationLogic":"ALL_MUST_PASS","limits":[
             {"name":"a","algorithm":"TOKEN_BUCKET","capacity":5,"refillRate":1,"key":"%s"}]}}""";
        assertEquals(403, post("/api/ratelimit/check", composite.formatted(secret, "bank:all")).getStatus());
        assertEquals(200, post("/api/ratelimit/check", composite.formatted(secret, "shop:all")).getStatus());

        ok(HttpMethod.POST, "/admin/api-keys/" + id + "/regenerate", null);
        ok(HttpMethod.PATCH, "/admin/api-keys/" + id, "{\"enabled\":true}");
        assertEquals(List.of(List.of("shop:*")),
            JsonPath.read(ok(HttpMethod.GET, "/admin/api-keys", null), "$[?(@.id == '" + id + "')].patterns"));
        assertEquals(400, call(HttpMethod.PATCH, "/admin/api-keys/" + id, "{}", AdminRole.OPERATOR).getStatus());
    }

    @Test
    void theGatewayCheckAnswersWithHeadersOnly() throws Exception {
        String secret = JsonPath.read(ok(HttpMethod.POST, "/admin/api-keys", "{\"name\":\"Gateway\"}"), "$.secret");
        ok(HttpMethod.PUT, "/admin/limits/gw", "{\"capacity\":1,\"refillRate\":1,\"algorithm\":\"TOKEN_BUCKET\"}");

        // The caller's own token for the service behind the gateway must not matter
        MockHttpServletResponse first = gateway(HttpMethod.GET, "gw", secret, "");
        assertEquals(200, first.getStatus());
        assertEquals("0", first.getHeader("X-RateLimit-Remaining"));
        assertEquals("", first.getContentAsString());
        MockHttpServletResponse second = gateway(HttpMethod.POST, "gw", secret, "");
        assertEquals(429, second.getStatus());
        assertEquals("true", second.getHeader("X-RateLimit-Exceeded"));
        assertEquals("1", second.getHeader("Retry-After"));
        assertEquals(403, gateway(HttpMethod.GET, "gw", secret, "?limited=403").getStatus());
        assertEquals(401, gateway(HttpMethod.GET, "gw", "wrong", "").getStatus());
        assertEquals(400, gateway(HttpMethod.GET, " ", secret, "").getStatus());
        assertEquals(400, gateway(HttpMethod.GET, "gw", secret, "?limited=200").getStatus());
    }

    private MockHttpServletResponse gateway(HttpMethod method, String key, String apiKey, String query) throws Exception {
        return mockMvc.perform(request(method, "/api/ratelimit/gateway" + query).header("X-RateLimit-Key", key)
            .header("X-Api-Key", apiKey).header("Authorization", "Bearer for-the-shop")).andReturn().getResponse();
    }

    private MockHttpServletResponse post(String path, String body) throws Exception {
        return mockMvc.perform(request(HttpMethod.POST, path).contentType(MediaType.APPLICATION_JSON).content(body))
            .andReturn().getResponse();
    }

    @Test
    void changesAreRecordedWithTheirUserAndWithoutSecrets() throws Exception {
        ok(HttpMethod.PUT, "/admin/limits/audited:1", "{\"capacity\":7,\"refillRate\":3}");
        call(HttpMethod.PUT, "/admin/limits/audited:1", "{\"capacity\":9,\"refillRate\":3}", AdminRole.VIEWER);
        call(HttpMethod.PUT, "/admin/limits/audited:1", "{\"capacity\":-1}", AdminRole.OPERATOR);
        ok(HttpMethod.GET, "/admin/limits/audited:1", null);

        String changes = call(HttpMethod.GET, "/admin/changes?path=audited:1&user=someone", null, AdminRole.VIEWER)
            .getContentAsString();
        assertEquals(List.of(7), JsonPath.read(changes, "$[*].sent.capacity"));
        assertEquals(List.of("PUT"), JsonPath.read(changes, "$[*].method"));

        ok(HttpMethod.POST, "/api/load-tests/setups",
            "{\"name\":\"audited\",\"settings\":" + SETTINGS.formatted("s", 1, 1, "STEADY", "null") + "}");
        String setup = ok(HttpMethod.GET, "/admin/changes?path=/setups", null);
        assertTrue(setup.contains("(hidden)") && !setup.contains("X-Demo"), setup);
    }

    @Test
    void aResetGivesTheFullLimitBackAndKeepsTheConfiguration() throws Exception {
        String secret = JsonPath.read(ok(HttpMethod.POST, "/admin/api-keys", "{\"name\":\"Reset\"}"), "$.secret");
        ok(HttpMethod.POST, "/api/ratelimit/config/keys/stuck:1", "{\"capacity\":1,\"refillRate\":1,\"algorithm\":\"FIXED_WINDOW\"}");
        ok(HttpMethod.POST, "/api/ratelimit/config/patterns/stuck:*", "{\"capacity\":1,\"refillRate\":1,\"algorithm\":\"FIXED_WINDOW\"}");
        for (String key : List.of("stuck:1", "stuck:/a b")) {
            assertEquals(200, check(key, secret));
            assertEquals(429, check(key, secret));
            String reset = "/admin/keys/reset?key=" + key; // encoded by MockMvc
            assertEquals(403, call(HttpMethod.POST, reset, null, AdminRole.VIEWER).getStatus());
            ok(HttpMethod.POST, reset, null);
            assertEquals(200, check(key, secret));
            assertEquals(429, check(key, secret));
        }
    }

    @Test
    void limitsCanHaveWindowsOfAnyLength() throws Exception {
        String secret = JsonPath.read(ok(HttpMethod.POST, "/admin/api-keys", "{\"name\":\"Plans\"}"), "$.secret");
        String daily = "{\"capacity\":1,\"algorithm\":\"SLIDING_WINDOW\",\"windowSeconds\":86400}";
        ok(HttpMethod.POST, "/api/ratelimit/config/patterns/daily:*", daily);
        assertEquals(86400, JsonPath.<Integer>read(ok(HttpMethod.GET, "/api/ratelimit/config", null),
            "$.patternConfigs['daily:*'].windowSeconds"));
        assertEquals(200, check("daily:1", secret));
        Thread.sleep(1100); // longer than the usual window
        assertEquals(429, check("daily:1", secret));

        String wrong = daily.replace("86400", "0");
        assertEquals(400, call(HttpMethod.POST, "/api/ratelimit/config/keys/daily:1", wrong, AdminRole.OPERATOR).getStatus());
        assertEquals(400, call(HttpMethod.POST, "/api/ratelimit/config/default", "{\"windowSeconds\":0}", AdminRole.OPERATOR).getStatus());
        assertEquals(3600, JsonPath.<Integer>read(ok(HttpMethod.PUT, "/admin/limits/hourly",
            "{\"capacity\":5,\"refillRate\":1,\"algorithm\":\"FIXED_WINDOW\",\"windowSeconds\":3600}"), "$.windowSeconds"));

        String plan = """
            {"key":"plan:1","apiKey":"%s","compositeConfig":{"limits":[
             {"name":"second","algorithm":"SLIDING_WINDOW","capacity":2},
             {"name":"month","algorithm":"SLIDING_WINDOW","capacity":3,"windowSeconds":%d}]}}""";
        assertEquals(400, post("/api/ratelimit/check", plan.formatted(secret, -1)).getStatus());
        String month = plan.formatted(secret, 30 * 86_400);
        assertEquals(200, post("/api/ratelimit/check", month).getStatus());
        assertEquals(200, post("/api/ratelimit/check", month).getStatus());
        Thread.sleep(1100);
        assertEquals(200, post("/api/ratelimit/check", month).getStatus());
        MockHttpServletResponse used = post("/api/ratelimit/check", month);
        assertEquals(429, used.getStatus());
        assertEquals("month", JsonPath.read(used.getContentAsString(), "$.limitingComponent"));
    }

    @Test
    void blockedKeysCanBeUnblockedAlsoWithASlash() throws Exception {
        blockedKeys.blockKey("GET:/login", Duration.ofMinutes(5), "Too fast");
        String blocked = ok(HttpMethod.GET, "/admin/abuse/blocked", null);
        assertEquals(List.of("Too fast"), JsonPath.read(blocked, "$.blockedKeys[?(@.key == 'GET:/login')].reason"));
        assertEquals(false, JsonPath.read(blocked, "$.enabled"));

        ok(HttpMethod.POST, "/admin/abuse/unblock?key=GET:/login", null);
        assertFalse(ok(HttpMethod.GET, "/admin/abuse/blocked", null).contains("GET:/login"));
    }

    @Test
    void theAddressOfAnAlertStaysSecret() throws Exception {
        String alert = "{\"name\":\"Team\",\"url\":\"%s\",\"rejections\":1000000}";
        assertEquals(403, call(HttpMethod.POST, "/api/alerts", alert.formatted("https://93.184.216.34/token"),
            AdminRole.VIEWER).getStatus());
        MockHttpServletResponse inside = call(HttpMethod.POST, "/api/alerts",
            alert.formatted("https://169.254.169.254/token"), AdminRole.OPERATOR);
        assertEquals(400, inside.getStatus());
        assertTrue(inside.getContentAsString().contains("public addresses"), inside.getContentAsString());

        String id = JsonPath.read(ok(HttpMethod.POST, "/api/alerts", alert.formatted("https://93.184.216.34/token")), "$.id");
        String list = call(HttpMethod.GET, "/api/alerts", null, AdminRole.VIEWER).getContentAsString();
        assertEquals(List.of("93.184.216.34"), JsonPath.read(list, "$[?(@.id == '" + id + "')].host"));
        String changes = ok(HttpMethod.GET, "/admin/changes?path=/api/alerts", null);
        assertTrue(changes.contains("(hidden)"), changes);
        assertFalse((list + changes).contains("token"), list + changes);
        ok(HttpMethod.DELETE, "/api/alerts/" + id, null);
        assertEquals(404, call(HttpMethod.DELETE, "/api/alerts/" + id, null, AdminRole.OPERATOR).getStatus());
    }

    @Test
    void healthReportsNeedAnApiKeyOrAnOperator() throws Exception {
        String report = "{\"keys\":\"shop:*\",\"cpuUtilization\":0.5}";
        assertEquals(401, post("/api/ratelimit/adaptive/health", report).getStatus());
        assertEquals(401, call(HttpMethod.POST, "/api/ratelimit/adaptive/health", report, AdminRole.VIEWER).getStatus());
        // Adaptive limits are turned off in this test
        assertEquals(409, call(HttpMethod.POST, "/api/ratelimit/adaptive/health", report, AdminRole.SUPER_ADMIN).getStatus());
    }

    @Test
    void loadTestSendsAllRequestsAndStaysOutOfTheHistory() throws Exception {
        ok(HttpMethod.POST, "/api/load-tests", SETTINGS.formatted("lt-steady", 100, 2, "STEADY", "\"FIXED_WINDOW\""));
        assertEquals(409, call(HttpMethod.POST, "/api/load-tests",
            SETTINGS.formatted("lt-other", 10, 1, "STEADY", "null"), AdminRole.OPERATOR).getStatus());
        String state = waitForEnd();
        assertEquals("FINISHED", JsonPath.read(state, "$.status"));
        int allowed = JsonPath.read(state, "$.allowed");
        int rejected = JsonPath.read(state, "$.rejected");
        assertEquals(0, JsonPath.<Integer>read(state, "$.failed"), state);
        assertTrue(allowed + rejected >= 190 && allowed + rejected <= 200, state);
        // Four clients with a fixed window of 10 each. The configured token bucket would let more through.
        assertEquals(40, allowed, state);
        assertTrue(ok(HttpMethod.GET, "/api/load-tests/results", null).contains(JsonPath.<String>read(state, "$.id")));

        history.flush();
        accessLog.flush();
        assertFalse(ok(HttpMethod.GET, "/admin/access-log?key=lt-", null).contains("lt-"));
        assertFalse(ok(HttpMethod.GET, "/api/analytics/report?from=" + Instant.now().minusSeconds(600) + "&to="
            + Instant.now().plusSeconds(60), null).contains("lt-"));
    }

    @Test
    void stopEndsALoadTest() throws Exception {
        String started = ok(HttpMethod.POST, "/api/load-tests", SETTINGS.formatted("lt-stop", 50, 60, "RAMP", "null"));
        Thread.sleep(500);
        ok(HttpMethod.POST, "/api/load-tests/" + JsonPath.read(started, "$.id") + "/stop", null);
        assertEquals("STOPPED", JsonPath.read(waitForEnd(), "$.status"));
    }

    @Test
    void headersAndSettingsAreChecked() throws Exception {
        String forbidden = SETTINGS.formatted("lt-h", 10, 1, "STEADY", "null").replace("X-Demo", "Host");
        MockHttpServletResponse response = call(HttpMethod.POST, "/api/load-tests", forbidden, AdminRole.OPERATOR);
        assertEquals(400, response.getStatus());
        assertTrue(response.getContentAsString().contains("Host"));
        assertEquals(400, call(HttpMethod.POST, "/api/load-tests",
            SETTINGS.formatted("lt-h", 0, 1, "STEADY", "null"), AdminRole.OPERATOR).getStatus());
    }

    @Test
    void theLoadTestHeaderDoesNotReplaceAnApiKey() throws Exception {
        assertEquals(401, mockMvc.perform(request(HttpMethod.POST, "/api/ratelimit/check")
            .header("X-SentinelFlow-Load-Test", "guess").contentType(MediaType.APPLICATION_JSON)
            .content("{\"key\":\"guess:0\",\"tokens\":1}")).andReturn().getResponse().getStatus());
    }

    @Test
    void setupsSchedulesAndReportsAreSaved() throws Exception {
        String settings = SETTINGS.formatted("saved", 10, 1, "BURST", "null");
        ok(HttpMethod.POST, "/api/load-tests/setups", "{\"name\":\"A/B test\",\"settings\":" + settings + "}");
        assertTrue(ok(HttpMethod.GET, "/api/load-tests/setups", null).contains("A/B test"));
        ok(HttpMethod.DELETE, "/api/load-tests/setups?name=A/B test", null);

        assertEquals(400, call(HttpMethod.POST, "/api/analytics/schedules",
            "{\"name\":\"x\",\"frequency\":\"DAILY\",\"hour\":8,\"timeZone\":\"Mars/One\"}", AdminRole.OPERATOR).getStatus());
        String schedule = ok(HttpMethod.POST, "/api/analytics/schedules",
            "{\"name\":\"Daily\",\"frequency\":\"DAILY\",\"hour\":8,\"timeZone\":\"Asia/Kolkata\"}");
        String id = JsonPath.read(schedule, "$.id");
        String report = ok(HttpMethod.POST, "/api/analytics/schedules/" + id + "/run", null);
        assertTrue(ok(HttpMethod.GET, "/api/analytics/reports", null).contains(JsonPath.<String>read(report, "$.id")));
        ok(HttpMethod.DELETE, "/api/analytics/reports/" + JsonPath.read(report, "$.id"), null);
        ok(HttpMethod.DELETE, "/api/analytics/schedules/" + id, null);
        assertEquals(400, call(HttpMethod.GET, "/api/analytics/report?from=2020-01-01T00:00:00Z&to=2020-01-02T00:00:00Z",
            null, AdminRole.VIEWER).getStatus());
    }
}
