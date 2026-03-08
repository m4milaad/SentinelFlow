package io.sentinelflow.security.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "ratelimiter.security.max-request-size=1KB",
    "ratelimiter.security.ip.whitelist=10.9.9.9"
})
@AutoConfigureMockMvc
class ApiAccessRulesTest {

    private static final String KEY_CONFIG = "{\"capacity\":5,\"refillRate\":1}";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AdminTokenService tokenService;
    @Autowired
    private AdminSecurityProperties properties;
    @LocalServerPort
    private int port;

    private String token(AdminTokenService service, AdminRole role) {
        return "Bearer " + service.issueToken(new AdminPrincipal("someone", Set.of(role), null));
    }

    @Test
    void managementEndpointsNeedALogin() throws Exception {
        for (String path : new String[] {"/api/ratelimit/config", "/api/ratelimit/schedule", "/api/ratelimit/geographic/rules",
            "/api/performance/history/x", "/metrics", "/admin/keys", "/admin/abuse/blocked", "/actuator/env", "/unknown"}) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        for (String path : new String[] {"/api/ratelimit/config/keys/k", "/api/ratelimit/config/reload", "/api/benchmark/run"}) {
            mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(KEY_CONFIG))
                .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void viewerReadsAndOperatorChanges() throws Exception {
        String viewer = token(tokenService, AdminRole.VIEWER);
        mockMvc.perform(get("/api/ratelimit/config").header("Authorization", viewer)).andExpect(status().isOk());
        mockMvc.perform(post("/api/ratelimit/config/keys/k").header("Authorization", viewer)
            .contentType(MediaType.APPLICATION_JSON).content(KEY_CONFIG)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/ratelimit/config/keys/k").header("Authorization", token(tokenService, AdminRole.OPERATOR))
            .contentType(MediaType.APPLICATION_JSON).content(KEY_CONFIG)).andExpect(status().isOk());
        mockMvc.perform(get("/api/ratelimit/config").header("Authorization", token(tokenService, AdminRole.SUPER_ADMIN)))
            .andExpect(status().isOk());
    }

    @Test
    void adaptiveOverrideShowsUpInTheStatus() throws Exception {
        String operator = token(tokenService, AdminRole.OPERATOR);
        mockMvc.perform(post("/api/ratelimit/adaptive/some-key/override").header("Authorization", operator)
            .contentType(MediaType.APPLICATION_JSON).content("{\"capacity\":7,\"refillRate\":3,\"reason\":\"test\"}"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/ratelimit/adaptive/some-key/status").header("Authorization", operator))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.adaptiveStatus.mode").value("OVERRIDE"))
            .andExpect(jsonPath("$.adaptiveStatus.recommendedLimits.capacity").value(7));
    }

    @Test
    void operatorCreatesAGeographicRule() throws Exception {
        String operator = token(tokenService, AdminRole.OPERATOR);
        String rule = "{\"name\":\"us\",\"keyPattern\":\"no-such-key\",\"countryCode\":\"US\",\"limits\":%s}";
        mockMvc.perform(post("/api/ratelimit/geographic/rules").header("Authorization", operator)
            .contentType(MediaType.APPLICATION_JSON).content(rule.formatted(KEY_CONFIG))).andExpect(status().isOk());
        mockMvc.perform(post("/api/ratelimit/geographic/rules").header("Authorization", operator)
            .contentType(MediaType.APPLICATION_JSON).content(rule.formatted("{}"))).andExpect(status().isBadRequest());
    }

    @Test
    void tokenForAnotherIssuerOrAudienceIsRejected() throws Exception {
        AdminSecurityProperties other = new AdminSecurityProperties();
        other.getJwt().setSigningKey(properties.getJwt().getSigningKey());
        other.getJwt().setIssuer("someone-else");
        mockMvc.perform(get("/metrics").header("Authorization", token(new AdminTokenService(other), AdminRole.SUPER_ADMIN)))
            .andExpect(status().isUnauthorized());
        other.getJwt().setIssuer(properties.getJwt().getIssuer());
        other.getJwt().setAudience("another-api");
        mockMvc.perform(get("/metrics").header("Authorization", token(new AdminTokenService(other), AdminRole.SUPER_ADMIN)))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void shortSigningKeyIsRefused() {
        AdminSecurityProperties weak = new AdminSecurityProperties();
        weak.getJwt().setSigningKey("too-short");
        assertThrows(IllegalStateException.class, () -> new AdminTokenService(weak));
    }

    @Test
    void loginAttemptsAreLimited() throws Exception {
        String body = "{\"username\":\"ops\",\"password\":\"wrong\"}";
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/admin/auth/token").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(r -> { r.setRemoteAddr("10.1.1.1"); return r; })).andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/admin/auth/token").contentType(MediaType.APPLICATION_JSON).content(body)
            .with(r -> { r.setRemoteAddr("10.1.1.1"); return r; })).andExpect(status().isTooManyRequests());
    }

    @Test
    void spoofedForwardedHeaderDoesNotPassTheIpWhitelist() throws Exception {
        String body = "{\"key\":\"k\",\"tokens\":1,\"apiKey\":\"api-key-1\"}";
        mockMvc.perform(post("/api/ratelimit/check").contentType(MediaType.APPLICATION_JSON).content(body)
            .header("X-Forwarded-For", "10.9.9.9")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/ratelimit/check").contentType(MediaType.APPLICATION_JSON).content(body)
            .with(r -> { r.setRemoteAddr("10.9.9.9"); return r; })).andExpect(status().isOk());
    }

    @Test
    void bodyWithoutContentLengthIsLimitedToo() throws Exception {
        byte[] body = ("{\"key\":\"" + "a".repeat(4000) + "\"}").getBytes(StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/ratelimit/check"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
            .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertEquals(413, client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
        }
    }
}
