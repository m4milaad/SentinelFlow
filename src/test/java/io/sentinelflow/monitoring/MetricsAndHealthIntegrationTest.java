package io.sentinelflow.monitoring;

import io.sentinelflow.security.admin.AdminPrincipal;
import io.sentinelflow.security.admin.AdminRole;
import io.sentinelflow.security.admin.AdminTokenService;
import org.springframework.http.HttpMethod;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import io.sentinelflow.TestHttp;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import io.sentinelflow.TestcontainersConfiguration;
import io.sentinelflow.models.MetricsResponse;
import io.sentinelflow.models.RateLimitRequest;

import static org.junit.jupiter.api.Assertions.*;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class MetricsAndHealthIntegrationTest {

    @LocalServerPort
    private int port;

    private final TestHttp restTemplate = new TestHttp();

    @Autowired
    private AdminTokenService tokenService;

    @Test
    void healthEndpoint_ShouldReturnHealthStatus() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "http://localhost:" + port + "/actuator/health", String.class);
        
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("status"));
    }

    @Test
    void metricsEndpoint_ShouldReturnInitialMetrics() {
        ResponseEntity<MetricsResponse> response = getMetrics();
        
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        
        MetricsResponse metrics = response.getBody();
        assertTrue(metrics.getTotalAllowedRequests() >= 0);
        assertTrue(metrics.getTotalDeniedRequests() >= 0);
        assertNotNull(metrics.getKeyMetrics());
    }

    @Test
    void rateLimitingAndMetrics_ShouldTrackRequestsAccurately() {
        String key = "integration-test-user";
        
        // Clear any existing metrics first by getting baseline
        MetricsResponse baselineMetrics = getMetrics().getBody();
        
        long baselineAllowed = baselineMetrics != null ? baselineMetrics.getTotalAllowedRequests() : 0;
        long baselineDenied = baselineMetrics != null ? baselineMetrics.getTotalDeniedRequests() : 0;
        
        // Make some rate limit requests
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        
        // First request should be allowed
        RateLimitRequest allowedRequest = new RateLimitRequest(key, 5, "api-key-1");
        HttpEntity<RateLimitRequest> allowedEntity = new HttpEntity<>(allowedRequest, headers);
        
        ResponseEntity<String> allowedResponse = restTemplate.postForEntity(
                "http://localhost:" + port + "/api/ratelimit/check", allowedEntity, String.class);
        
        assertEquals(200, allowedResponse.getStatusCode().value());
        assertTrue(allowedResponse.getBody().contains("\"allowed\":true"));
        
        // Make requests that will eventually be denied
        for (int i = 0; i < 3; i++) {
            RateLimitRequest request = new RateLimitRequest(key, 5, "api-key-1");
            HttpEntity<RateLimitRequest> entity = new HttpEntity<>(request, headers);
            restTemplate.postForEntity(
                    "http://localhost:" + port + "/api/ratelimit/check", entity, String.class);
        }
        
        // Check metrics
        ResponseEntity<MetricsResponse> metricsResponse = getMetrics();
        
        assertEquals(200, metricsResponse.getStatusCode().value());
        MetricsResponse metrics = metricsResponse.getBody();
        assertNotNull(metrics);
        
        // Should have more total requests than baseline
        assertTrue(metrics.getTotalAllowedRequests() > baselineAllowed);
        
        assertTrue(metrics.getKeyMetrics().containsKey(key), 
                "Expected key: " + key + ", available keys: " + metrics.getKeyMetrics().keySet());
        MetricsResponse.KeyMetrics keyMetrics = metrics.getKeyMetrics().get(key);
        assertTrue(keyMetrics.getAllowedRequests() > 0);
        assertTrue(keyMetrics.getLastAccessTime() > 0);
    }

    @Test
    void actuatorEndpoint_ShouldListAvailableEndpoints() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "http://localhost:" + port + "/actuator", String.class);
        
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("health"));
    }

    private ResponseEntity<MetricsResponse> getMetrics() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(tokenService.issueToken(new AdminPrincipal("viewer", Set.of(AdminRole.VIEWER), null)));
        return restTemplate.exchange("http://localhost:" + port + "/metrics", HttpMethod.GET,
                new HttpEntity<>(headers), MetricsResponse.class);
    }
}
