package io.sentinelflow.monitoring;

import com.jayway.jsonpath.JsonPath;
import io.sentinelflow.TestHttp;
import io.sentinelflow.TestcontainersConfiguration;
import io.sentinelflow.security.admin.AdminPrincipal;
import io.sentinelflow.security.admin.AdminRole;
import io.sentinelflow.security.admin.AdminTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MetricsAndHealthIntegrationTest {

    @LocalServerPort
    private int port;
    @Autowired
    private AdminTokenService tokens;
    private final TestHttp http = new TestHttp();

    private String send(HttpMethod method, String path, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(tokens.issueToken(new AdminPrincipal("viewer", Set.of(AdminRole.VIEWER), null)));
        return http.exchange("http://localhost:" + port + path, method, new HttpEntity<>(body, headers), String.class).getBody();
    }

    @Test
    void checksShowUpInTheMetrics() {
        for (int i = 0; i < 4; i++) { // 10 tokens, and 2 more each second
            send(HttpMethod.POST, "/api/ratelimit/check", "{\"key\": \"metrics:1\", \"tokens\": 5, \"apiKey\": \"api-key-1\"}");
        }
        String metrics = send(HttpMethod.GET, "/metrics", null);
        int allowed = JsonPath.read(metrics, "$.keyMetrics['metrics:1'].allowedRequests");
        int denied = JsonPath.read(metrics, "$.keyMetrics['metrics:1'].deniedRequests");
        assertEquals(4, allowed + denied);
        assertTrue(allowed >= 1);
        assertTrue((int) JsonPath.read(metrics, "$.totalAllowedRequests") >= allowed);
    }

    @Test
    void healthIsPublic() {
        assertTrue(http.getForEntity("http://localhost:" + port + "/actuator/health", String.class).getBody()
            .contains("\"status\""));
    }
}
