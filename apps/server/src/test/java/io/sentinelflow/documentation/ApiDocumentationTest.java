package io.sentinelflow.documentation;

import com.jayway.jsonpath.JsonPath;
import io.sentinelflow.TestHttp;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiDocumentationTest {

    /** Features whose page has its own table, with paths that start after this one. */
    private static final Map<String, String> PAGES = Map.of(
        "/api/ratelimit/schedule", "schedules.md",
        "/api/ratelimit/geographic", "geographic-rate-limiting.md",
        "/api/ratelimit/adaptive", "adaptive-rate-limiting.md");

    @LocalServerPort
    private int port;

    private final TestHttp http = new TestHttp();

    private String get(String path) {
        ResponseEntity<String> response = http.getForEntity("http://localhost:" + port + path, String.class);
        assertEquals(200, response.getStatusCode().value());
        return response.getBody();
    }

    @Test
    void theDocsHaveEveryEndpoint() throws IOException {
        Map<String, Map<String, Object>> paths = JsonPath.read(get("/v3/api-docs"), "$.paths");
        assertTrue(paths.size() > 50, "Only " + paths.keySet());
        List<String> missing = new TreeSet<>(paths.keySet()).stream().filter(path -> !isDocumented(path)).toList();
        assertEquals(List.of(), missing);
    }

    private static boolean isDocumented(String path) {
        try {
            for (Map.Entry<String, String> page : PAGES.entrySet()) {
                if (path.startsWith(page.getKey())) {
                    String rest = path.substring(page.getKey().length());
                    String text = Files.readString(Path.of("../../docs/guides", page.getValue()));
                    return text.contains(" " + (rest.isEmpty() ? "/" : rest) + "`") || text.contains(path);
                }
            }
            return Files.readString(Path.of("../../docs/guides/api.md")).contains(path);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void theServerDescribesItself() {
        String api = get("/v3/api-docs");
        assertEquals("SentinelFlow API", JsonPath.read(api, "$.info.title"));
        assertEquals(VersionTest.VERSION, JsonPath.read(api, "$.info.version"));
        assertEquals("Apache License 2.0", JsonPath.read(api, "$.info.license.name"));
        assertTrue(get("/swagger-ui/index.html").contains("Swagger UI"));
    }
}
