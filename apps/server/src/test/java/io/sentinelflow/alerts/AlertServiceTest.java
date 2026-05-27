package io.sentinelflow.alerts;

import com.sun.net.httpserver.HttpServer;
import io.sentinelflow.history.TrafficHistory;
import io.sentinelflow.monitoring.MetricsService;
import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.security.ApiKeyRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AlertServiceTest {

    private final JsonMapper json = JsonMapper.shared();
    private final InMemorySharedStore store = new InMemorySharedStore();
    private final TrafficHistory history = new TrafficHistory(store);
    private final ApiKeyRegistry apiKeys = new ApiKeyRegistry(store, json);
    private final MetricsService metrics = mock(MetricsService.class);
    private final AlertService alerts = instance();
    private final List<String> received = new CopyOnWriteArrayList<>();
    private final Instant now = Instant.now();
    private volatile int answer = 200;
    private HttpServer server;
    private String url;

    private AlertService instance() {
        return new AlertService(store, json, new AlertSender(true, json), history, apiKeys, metrics);
    }

    @BeforeEach
    void startReceiver() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            received.add(json.readTree(exchange.getRequestBody().readAllBytes()).get("text").asString());
            exchange.getResponseHeaders().add("Location", "/again");
            exchange.sendResponseHeaders(answer, -1);
            exchange.close();
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
    }

    @AfterEach
    void stopReceiver() {
        server.stop(0);
    }

    private void reject(String key, int times) {
        for (int i = 0; i < times; i++) {
            history.record(key, "TOKEN_BUCKET", null, false, 1);
        }
        history.flush();
    }

    @Test
    void tellsOnceAboutKeysThatKeepHittingTheirLimit() {
        alerts.create("Team", url, 10);
        reject("quiet", 9);
        reject("user:1:`<b>", 12);
        reject("loud", 20);

        alerts.check(now);
        alerts.check(now.plusSeconds(30));
        instance().check(now); // another instance of the server

        assertEquals(List.of("SentinelFlow: rejected in the last 5 minutes: `loud` 20 times, `user:1:<b>` 12 times."), received);
    }

    @Test
    void listsOnlyAFewOfManyKeys() {
        alerts.create("Team", url, 1);
        for (int i = 0; i < 8; i++) {
            reject("key" + i, 1);
        }

        alerts.check(now);

        assertEquals(1, received.size());
        assertTrue(received.getFirst().endsWith(" and 3 more."), received.getFirst());
    }

    @Test
    void triesAgainLaterWhenTheAlertWasNotAccepted() {
        alerts.create("Team", url, 1);
        reject("loud", 1);

        answer = 302; // not followed
        alerts.check(now);
        alerts.check(now.plusSeconds(30));
        assertEquals(1, received.size());

        answer = 204;
        alerts.check(now.plus(Duration.ofMinutes(5)));
        alerts.check(now.plus(Duration.ofMinutes(6)));
        assertEquals(2, received.size());
    }

    @Test
    void tellsAWeekAndADayBeforeAnApiKeyExpires() {
        alerts.create("Team", url, 1);
        Instant end = now.plus(Duration.ofDays(30));
        apiKeys.create("Shop", end);
        apiKeys.create("Endless", null);
        apiKeys.setEnabled(apiKeys.create("Off", end).apiKey().id(), false);

        alerts.check(end.minus(Duration.ofDays(8)));
        assertEquals(0, received.size());
        alerts.check(end.minus(Duration.ofDays(6)));
        alerts.check(end.minus(Duration.ofDays(5)));
        assertEquals(1, received.size());
        assertTrue(received.getFirst().contains("`Shop` stops working on "), received.getFirst());
        alerts.check(end.minus(Duration.ofHours(5)));
        alerts.check(end.plusSeconds(1));
        assertEquals(2, received.size());
    }

    @Test
    void tellsWhenRedisIsLostAndBack() {
        alerts.create("Team", url, 1);
        alerts.check(now); // never connected: Redis is turned off
        alerts.check(now);
        when(metrics.isRedisConnected()).thenReturn(true);
        alerts.check(now);
        when(metrics.isRedisConnected()).thenReturn(false);
        alerts.check(now);
        when(metrics.isRedisConnected()).thenReturn(true);
        alerts.check(now); // just a hiccup
        assertEquals(0, received.size());

        when(metrics.isRedisConnected()).thenReturn(false);
        alerts.check(now);
        alerts.check(now);
        alerts.check(now);
        when(metrics.isRedisConnected()).thenReturn(true);
        alerts.check(now);
        assertEquals(2, received.size());
        assertTrue(received.get(0).contains("cannot reach Redis"));
        assertTrue(received.get(1).contains("reaches Redis again"));
    }

    @Test
    void testMessageReportsWhatWentWrongWithoutTheAddress() {
        AlertTarget target = alerts.create("Team", url, 1);
        alerts.sendTest(target.id());
        assertEquals(1, received.size());

        answer = 404;
        String message = assertThrows(ApiException.class, () -> alerts.sendTest(target.id())).getMessage();
        assertEquals("127.0.0.1 answered 404", message);
        server.stop(0);
        message = assertThrows(ApiException.class, () -> alerts.sendTest(target.id())).getMessage();
        assertFalse(message.contains("hook"), message);

        alerts.delete(target.id());
        assertThrows(ApiException.class, () -> alerts.sendTest(target.id()));
        assertThrows(ApiException.class, () -> alerts.delete(target.id()));
    }

    @Test
    void hasAMaximum() {
        for (int i = 0; i < 20; i++) {
            alerts.create("Team " + i, url, 1);
        }
        assertThrows(ApiException.class, () -> alerts.create("One more", url, 1));
    }
}
