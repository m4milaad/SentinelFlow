package io.sentinelflow.loadtest;

import io.sentinelflow.loadtest.LoadTestState.Status;
import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.api.RateLimitRequest;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Sends real HTTP requests to this server's own /api/ratelimit/check. One test at a time over all instances.
 * State goes through the shared store, so any instance can show or stop a test.
 */
@Service
public class LoadTestService {

    /**
     * Carries a random value that only the running test knows. With it a check needs no API key,
     * and it is kept out of the access log and the traffic history.
     */
    public static final String HEADER = "X-SentinelFlow-Load-Test";

    public record Setup(String name, LoadTestSettings settings) {}

    private record Active(LoadTestRun run, String token) {}

    private static final Logger logger = LoggerFactory.getLogger(LoadTestService.class);
    private static final String STATE = "load-test";
    private static final String SETUPS = "load-test-setups";
    private static final String RESULTS = "load-test-results";
    private static final String LOCK = "load-test";
    private static final int MAX_RESULTS = 30;

    private final SharedStore store;
    private final ObjectMapper json;
    private final Environment environment;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private volatile Active active;

    public LoadTestService(SharedStore store, ObjectMapper json, Environment environment) {
        this.store = store;
        this.json = json;
        this.environment = environment;
    }

    /** The settings of the running test when this request belongs to it, otherwise null. */
    public LoadTestSettings settingsFor(String headerValue, String key) {
        Active current = active;
        if (headerValue == null || current == null || !key.startsWith(current.run.settings.keyPrefix() + ":")
            || !MessageDigest.isEqual(headerValue.getBytes(StandardCharsets.UTF_8),
                current.token.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        return current.run.settings;
    }

    public LoadTestState start(LoadTestSettings settings) {
        if (settings.algorithm() == RateLimitAlgorithm.COMPOSITE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Composite needs a definition of its own, choose another algorithm");
        }
        String token = UUID.randomUUID().toString();
        HttpRequest.Builder request = request(settings, token);
        // Ends by itself if this instance dies during the test
        if (!store.tryLock(LOCK, Duration.ofMillis(settings.seconds() * 1000L + settings.timeoutMs() + 10_000L))) {
            throw new ApiException(HttpStatus.CONFLICT, "Another load test is still running");
        }
        LoadTestRun run = new LoadTestRun(settings);
        LoadTestState state = run.state(Status.RUNNING);
        try {
            store.remove(STATE, "stop");
            publish(state);
        } catch (DataAccessException e) {
            store.unlock(LOCK);
            throw e;
        }
        active = new Active(run, token);
        executor.submit(() -> drive(run, request));
        return state;
    }

    /** The running or latest test. */
    public Optional<LoadTestState> current() {
        String value = store.entries(STATE).get("current");
        if (value == null) {
            return Optional.empty();
        }
        LoadTestState state = json.readValue(value, LoadTestState.class);
        // The instance that ran it is gone
        boolean abandoned = state.status() == Status.RUNNING
            && state.updatedAt().isBefore(Instant.now().minusSeconds(15));
        return Optional.of(!abandoned ? state : new LoadTestState(state.id(), state.settings(), Status.STOPPED,
            state.startedAt(), state.updatedAt(), state.allowed(), state.rejected(), state.failed(),
            state.lastError(), state.latency(), state.perSecond()));
    }

    /** Sends no more requests. Those under way still finish. */
    public void stop(String id) {
        store.put(STATE, "stop", id);
        Active current = active;
        if (current != null && current.run.id.equals(id)) {
            current.run.stopped = true;
        }
    }

    public List<LoadTestState> results() {
        return store.list(RESULTS).stream().map(value -> json.readValue(value, LoadTestState.class)).toList();
    }

    public List<Setup> setups() {
        return store.entries(SETUPS).values().stream().map(value -> json.readValue(value, Setup.class))
            .sorted(Comparator.comparing(Setup::name)).toList();
    }

    public void saveSetup(Setup setup) {
        store.put(SETUPS, setup.name(), json.writeValueAsString(setup));
    }

    public void deleteSetup(String name) {
        if (!store.remove(SETUPS, name)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "This setup does not exist any more");
        }
    }

    private HttpRequest.Builder request(LoadTestSettings settings, String token) {
        // shortcut: plain HTTP on localhost. A server that terminates TLS itself needs its own scheme and trust here.
        String url = "http://localhost:" + environment.getProperty("local.server.port", "8080")
            + environment.getProperty("server.servlet.context-path", "") + "/api/ratelimit/check";
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofMillis(settings.timeoutMs()));
        Map<String, String> headers = settings.headers() != null ? settings.headers() : Map.of();
        headers.forEach((name, value) -> {
            try {
                request.setHeader(name, value);
            } catch (IllegalArgumentException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "The header " + name + " cannot be sent", e);
            }
        });
        return request.setHeader("Content-Type", "application/json").setHeader(HEADER, token);
    }

    private void drive(LoadTestRun run, HttpRequest.Builder request) {
        LoadTestSettings settings = run.settings;
        Semaphore clients = new Semaphore(settings.clients());
        try (HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).executor(executor).build()) {
            HttpRequest[] requests = new HttpRequest[settings.clients()];
            for (int i = 0; i < requests.length; i++) {
                String body = json.writeValueAsString(
                    new RateLimitRequest(settings.keyPrefix() + ":" + i, settings.tokens()));
                requests[i] = request.copy().POST(HttpRequest.BodyPublishers.ofString(body)).build();
            }

            long total = (long) settings.rate() * settings.seconds();
            long sent = 0;
            double due = settings.pattern() == LoadTestSettings.Pattern.BURST ? total : 0;
            double last = 0;
            double published = 0;
            while (!run.stopped) {
                double now = Math.min(run.elapsedSeconds(), settings.seconds());
                if (settings.pattern() != LoadTestSettings.Pattern.BURST) {
                    due += settings.rate() * settings.pattern().shareAt((now + last) / 2 / settings.seconds()) * (now - last);
                }
                last = now;
                // Rounded: a steady test must not miss its last request over a floating point error
                while (sent < Math.round(due) && !run.stopped && run.elapsedSeconds() < settings.seconds() + 0.5) {
                    if (!clients.tryAcquire(200, TimeUnit.MILLISECONDS)) {
                        break; // All clients are busy: back to the outer loop, which also looks for a stop
                    }
                    HttpRequest next = requests[(int) (sent++ % requests.length)];
                    executor.submit(() -> {
                        try {
                            send(http, next, run);
                        } finally {
                            clients.release();
                        }
                    });
                    if (run.elapsedSeconds() - published >= 1) {
                        published = run.elapsedSeconds();
                        publishAndCheckStop(run);
                    }
                }
                if (now >= settings.seconds() || (sent >= total && settings.pattern() == LoadTestSettings.Pattern.BURST)) {
                    break;
                }
                if (run.elapsedSeconds() - published >= 1) {
                    published = run.elapsedSeconds();
                    publishAndCheckStop(run);
                }
                Thread.sleep(5);
            }
            clients.tryAcquire(settings.clients(), settings.timeoutMs() + 1000L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            run.stopped = true;
        } catch (RuntimeException e) {
            logger.error("Load test ended early", e);
            run.failed("The test ended early");
            run.stopped = true;
        } finally {
            active = null;
            finish(run.state(run.stopped ? Status.STOPPED : Status.FINISHED));
        }
    }

    private static void send(HttpClient http, HttpRequest request, LoadTestRun run) {
        long start = System.nanoTime();
        try {
            int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status == 200 || status == 429) {
                run.answered(status == 200, System.nanoTime() - start);
            } else {
                run.failed("The server answered with status " + status);
            }
        } catch (HttpTimeoutException e) {
            run.failed("No answer within " + run.settings.timeoutMs() + " ms");
        } catch (IOException e) {
            run.failed("Connection failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void publishAndCheckStop(LoadTestRun run) {
        try {
            publish(run.state(Status.RUNNING));
            if (run.id.equals(store.entries(STATE).get("stop"))) {
                run.stopped = true;
            }
        } catch (DataAccessException e) {
            logger.debug("Load test state not written: {}", e.getMessage());
        }
    }

    private void finish(LoadTestState state) {
        try {
            publish(state);
            store.prepend(RESULTS, List.of(json.writeValueAsString(state)), MAX_RESULTS);
            store.unlock(LOCK);
        } catch (DataAccessException e) {
            logger.warn("Load test result not saved: {}", e.getMessage());
        }
    }

    private void publish(LoadTestState state) {
        store.put(STATE, "current", json.writeValueAsString(state));
    }

    @PreDestroy
    void shutdown() {
        Active current = active;
        if (current != null) {
            current.run.stopped = true;
        }
        executor.shutdown();
    }
}
