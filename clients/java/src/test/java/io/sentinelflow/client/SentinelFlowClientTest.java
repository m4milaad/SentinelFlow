package io.sentinelflow.client;

import com.sun.net.httpserver.HttpServer;
import io.sentinelflow.client.SentinelFlowClient.OnFailure;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;

class SentinelFlowClientTest {

    private HttpServer server;
    private volatile int status = 200;
    private volatile long delay;
    private final AtomicReference<String> received = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.getResponseHeaders().set("X-RateLimit-Limit", "10");
            exchange.getResponseHeaders().set("X-RateLimit-Remaining", "4");
            if (status == 429) {
                exchange.getResponseHeaders().set("Retry-After", "3");
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private SentinelFlowClient client(OnFailure onFailure) {
        return new SentinelFlowClient("http://localhost:" + server.getAddress().getPort() + "/", "k", Duration.ofMillis(300), onFailure);
    }

    @Test
    void readsTheAnswer() {
        assertEquals(new RateLimitResult(true, true, 10L, 4L, null), client(OnFailure.BLOCK).check("a\"\\\nü", 2));
        assertEquals("{\"key\":\"a\\\"\\\\\\u000aü\",\"tokens\":2,\"apiKey\":\"k\"}", received.get());
        status = 429;
        assertEquals(new RateLimitResult(false, true, 10L, 4L, Duration.ofSeconds(3)), client(OnFailure.ALLOW).check("a"));
    }

    @Test
    void anOutageIsNotMistakenForALimit() {
        RateLimitResult allowed = new RateLimitResult(true, false, null, null, null);
        for (int problem : new int[] {401, 403, 500, 503}) {
            status = problem;
            assertEquals(allowed, client(OnFailure.ALLOW).check("a"));
            assertFalse(client(OnFailure.BLOCK).check("a").allowed());
        }
        delay = 2000;
        assertTimeout(Duration.ofSeconds(1), () -> assertEquals(allowed, client(OnFailure.ALLOW).check("a")));
        SentinelFlowClient client = client(OnFailure.ALLOW);
        server.stop(0);
        assertEquals(allowed, client.check("a"));
    }

    @Test
    void refusesAnEmptyKey() {
        assertThrows(IllegalArgumentException.class, () -> client(OnFailure.ALLOW).check(" "));
    }
}
