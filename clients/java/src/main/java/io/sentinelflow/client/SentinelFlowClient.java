package io.sentinelflow.client;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicLong;

/** Talks to a SentinelFlow server. Needs only the JDK, and is safe to share between threads. */
public final class SentinelFlowClient {

    /** What to answer when the server cannot be reached, takes too long or refuses the API key. */
    public enum OnFailure { ALLOW, BLOCK }

    private static final System.Logger logger = System.getLogger(SentinelFlowClient.class.getName());
    private static final long WARN_EVERY_MS = 10_000;

    private final String url;
    private final String apiKey;
    private final Duration timeout;
    private final OnFailure onFailure;
    private final HttpClient http;
    private final AtomicLong lastWarning = new AtomicLong();

    /**
     * @param url     for example {@code http://localhost:8080}
     * @param apiKey  null if the server needs none
     * @param timeout how long a call may be held up at most
     */
    public SentinelFlowClient(String url, String apiKey, Duration timeout, OnFailure onFailure) {
        this.url = url.replaceAll("/+$", "");
        this.apiKey = apiKey;
        this.timeout = timeout;
        this.onFailure = Objects.requireNonNull(onFailure);
        this.http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(timeout).build();
    }

    public RateLimitResult check(String key) {
        return check(key, 1);
    }

    /** Takes {@code tokens} from the limit of {@code key}, if there are that many. Never throws for a server problem. */
    public RateLimitResult check(String key, int tokens) {
        if (key == null || key.isBlank() || tokens < 1) {
            throw new IllegalArgumentException("Needs a key and at least 1 token");
        }
        String body = "{\"key\":" + json(key) + ",\"tokens\":" + tokens
            + (apiKey != null ? ",\"apiKey\":" + json(apiKey) : "") + "}";
        try {
            HttpResponse<Void> response = post("/api/ratelimit/check", body);
            int status = response.statusCode();
            if (status == 200 || status == 429) {
                OptionalLong retryAfter = response.headers().firstValueAsLong("Retry-After");
                return new RateLimitResult(status == 200, true, header(response, "X-RateLimit-Limit"),
                    header(response, "X-RateLimit-Remaining"),
                    status == 429 && retryAfter.isPresent() ? Duration.ofSeconds(retryAfter.getAsLong()) : null);
            }
            return notChecked(status == 401 || status == 403
                ? "the server refuses the API key, or this address (" + status + ")" : "the server answered " + status);
        } catch (IOException e) {
            return notChecked(e.toString());
        }
    }

    /**
     * Tells the server how this service is doing, so that it can adapt the limits. Send it about every 15 seconds.
     *
     * @param keys              the rate limit keys whose requests end up here, such as {@code shop:*}
     * @param instance          tells several instances of this service apart
     * @param cpuUtilization    0 to 1, null if unknown
     * @param errorRate         share of failed requests, 0 to 1, null if unknown
     * @param responseTimeP95Ms null if unknown
     * @throws IOException if the server did not take it
     */
    public void reportHealth(String keys, String instance, Double cpuUtilization, Double errorRate,
                             Double responseTimeP95Ms) throws IOException {
        int status = post("/api/ratelimit/adaptive/health", "{\"keys\":" + json(keys) + ",\"instance\":" + json(instance)
            + ",\"cpuUtilization\":" + cpuUtilization + ",\"errorRate\":" + errorRate
            + ",\"responseTimeP95Ms\":" + responseTimeP95Ms + "}").statusCode();
        if (status != 204) {
            throw new IOException("SentinelFlow answered " + status);
        }
    }

    private HttpResponse<Void> post(String path, String body) throws IOException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url + path)).timeout(timeout)
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if (apiKey != null) {
            request.header("X-Api-Key", apiKey);
        }
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.discarding());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }

    private RateLimitResult notChecked(String why) {
        long now = System.currentTimeMillis();
        long last = lastWarning.get();
        if (now - last >= WARN_EVERY_MS && lastWarning.compareAndSet(last, now)) {
            logger.log(Level.WARNING, "Rate limits are not checked, all calls are {0}: {1}",
                onFailure == OnFailure.ALLOW ? "allowed" : "blocked", why);
        }
        return new RateLimitResult(onFailure == OnFailure.ALLOW, false, null, null, null);
    }

    private static Long header(HttpResponse<?> response, String name) {
        OptionalLong value = response.headers().firstValueAsLong(name);
        return value.isPresent() ? value.getAsLong() : null;
    }

    private static String json(String text) {
        if (text == null) {
            return "null";
        }
        StringBuilder json = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') {
                json.append('\\').append(c);
            } else if (c < ' ') {
                json.append(String.format("\\u%04x", (int) c));
            } else {
                json.append(c);
            }
        }
        return json.append('"').toString();
    }
}
