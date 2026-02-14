package io.sentinelflow.ratelimit.api;

import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.security.admin.AdminPrincipal;
import io.sentinelflow.security.admin.AdminRole;
import io.sentinelflow.security.admin.AdminTokenService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"ratelimiter.geographic.enabled=false"})
@AutoConfigureMockMvc
class AdminControllerTest {

    private static final String LIMITS = """
        {"capacity": 20, "refillRate": 10, "cleanupIntervalMs": 120000, "algorithm": "SLIDING_WINDOW"}""";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AdminTokenService tokenService;

    @Autowired
    private RateLimiterService rateLimiterService;

    private ResultActions perform(AdminRole role, MockHttpServletRequestBuilder request) throws Exception {
        String token = tokenService.issueToken(new AdminPrincipal(role.name(), Set.of(role), null));
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions save(AdminRole role, String key, String body) throws Exception {
        return perform(role, put("/admin/limits/{key}", key).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void aKeyWithoutItsOwnLimitsShowsTheDefaultOnes() throws Exception {
        perform(AdminRole.VIEWER, get("/admin/limits/admin-default"))
            .andExpect(status().isOk())
            .andExpect(content().json("""
                {"key": "admin-default", "capacity": 10, "refillRate": 2, "cleanupIntervalMs": 60000,
                 "algorithm": "TOKEN_BUCKET", "testMode": false, "windowSeconds": null}""", JsonCompareMode.STRICT));
    }

    @Test
    void savedLimitsComeBackFieldByField() throws Exception {
        String expected = """
            {"key": "admin-update", "capacity": 20, "refillRate": 10, "cleanupIntervalMs": 120000,
             "algorithm": "SLIDING_WINDOW", "testMode": true, "windowSeconds": 90}""";

        save(AdminRole.OPERATOR, "admin-update", """
            {"capacity": 20, "refillRate": 10, "cleanupIntervalMs": 120000, "algorithm": "SLIDING_WINDOW",
             "testMode": true, "windowSeconds": 90}""")
            .andExpect(status().isOk())
            .andExpect(content().json(expected, JsonCompareMode.STRICT));
        perform(AdminRole.VIEWER, get("/admin/limits/admin-update"))
            .andExpect(content().json(expected, JsonCompareMode.STRICT));
    }

    @Test
    void limitsWithOnlyTheRequiredFieldsGetTheUsualOnes() throws Exception {
        save(AdminRole.OPERATOR, "admin-minimal", """
            {"capacity": 7, "refillRate": 3}""")
            .andExpect(status().isOk())
            .andExpect(content().json("""
                {"key": "admin-minimal", "capacity": 7, "refillRate": 3, "cleanupIntervalMs": 60000,
                 "algorithm": "TOKEN_BUCKET", "testMode": false, "windowSeconds": null}""", JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}",
        "{\"capacity\": 5}",
        "{\"refillRate\": 5}",
        "{\"capacity\": -1, \"refillRate\": 1}",
        "{\"capacity\": 1, \"refillRate\": 0}",
        "{\"capacity\": 1, \"refillRate\": 1, \"cleanupIntervalMs\": 999}",
        "{\"capacity\": 1, \"refillRate\": 1, \"windowSeconds\": 0}",
        "{\"capacity\": 1, \"refillRate\": 1, \"algorithm\": \"NOPE\"}",
        "{\"capacity\": 99999999999, \"refillRate\": 1}",
        "not json",
        ""
    })
    void limitsThatMakeNoSenseAreAClientError(String body) throws Exception {
        save(AdminRole.OPERATOR, "admin-invalid", body)
            .andExpect(status().isBadRequest())
            .andExpect(content().json("""
                {"error": "Invalid request"}""", JsonCompareMode.STRICT));
    }

    @Test
    void aViewerCannotChangeLimits() throws Exception {
        save(AdminRole.VIEWER, "admin-viewer", LIMITS).andExpect(status().isForbidden());
    }

    @Test
    void aSuperAdminMayDoWhatAnOperatorMay() throws Exception {
        save(AdminRole.SUPER_ADMIN, "admin-super", LIMITS).andExpect(status().isOk());
    }

    @Test
    void nobodyGetsInWithoutAValidToken() throws Exception {
        mockMvc.perform(get("/admin/limits/test-key")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/keys")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/keys").header(HttpHeaders.AUTHORIZATION, "Bearer invalid.token.here"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void removedLimitsAreGoneAndASecondRemovalFindsNothing() throws Exception {
        save(AdminRole.OPERATOR, "admin-delete", LIMITS);

        perform(AdminRole.OPERATOR, delete("/admin/limits/admin-delete"))
            .andExpect(status().isOk())
            .andExpect(content().string("Limits removed for key: admin-delete"));
        perform(AdminRole.OPERATOR, delete("/admin/limits/admin-delete")).andExpect(status().isNotFound());
    }

    @Test
    void theKeyListCountsAndDescribesTheKeysInUse() throws Exception {
        rateLimiterService.clearBuckets();
        rateLimiterService.isAllowed("admin-listed", 1);
        long lastAccess = rateLimiterService.getBucketHolders().get("admin-listed").getLastAccessTime();

        perform(AdminRole.VIEWER, get("/admin/keys"))
            .andExpect(status().isOk())
            .andExpect(content().json("""
                {"keys": [{"key": "admin-listed", "capacity": 10, "refillRate": 2, "cleanupIntervalMs": 60000,
                           "algorithm": "TOKEN_BUCKET", "lastAccessTime": %d, "active": true}],
                 "totalKeys": 1, "activeKeys": 1}""".formatted(lastAccess), JsonCompareMode.STRICT));
    }
}
