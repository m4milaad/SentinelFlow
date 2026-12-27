package io.sentinelflow.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs in a Spring Boot application, against a real SentinelFlow server with a limit of at most 100 per key. */
@EnabledIfEnvironmentVariable(named = "SENTINELFLOW_URL", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "sentinelflow.timeout=5s")
class RateLimitedTest {

    @SpringBootApplication
    @RestController
    static class Shop {

        @GetMapping("/search")
        @RateLimited(key = "'search:' + #user")
        String search(@RequestParam String user) {
            return "found";
        }
    }

    @Value("${local.server.port}")
    private int port;
    @Autowired
    private SentinelFlowClient client;

    @Test
    void answers429OverTheLimit() throws Exception {
        String user = UUID.randomUUID().toString();
        HttpClient http = HttpClient.newHttpClient();
        HttpRequest search = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/search?user=" + user)).build();
        assertEquals("found", http.send(search, HttpResponse.BodyHandlers.ofString()).body());
        RateLimitResult rest = client.check("search:" + user);
        assertTrue(rest.checked(), "SentinelFlow must answer");
        assertEquals(rest.limit() - 2, rest.remaining());

        client.check("search:" + user, (int) (long) rest.remaining());
        HttpResponse<String> refused = http.send(search, HttpResponse.BodyHandlers.ofString());
        for (int i = 0; i < 200 && refused.statusCode() == 200; i++) { // the limit refills meanwhile
            refused = http.send(search, HttpResponse.BodyHandlers.ofString());
        }
        assertEquals(429, refused.statusCode());
        assertNotNull(refused.headers().firstValue("Retry-After").orElse(null));
    }
}
