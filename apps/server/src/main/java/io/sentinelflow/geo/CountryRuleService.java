package io.sentinelflow.geo;

import io.sentinelflow.platform.storage.SavedMap;
import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.ratelimit.api.RateLimitRequest;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.UnaryOperator;

/** The country rules of all instances, and the check of a request against them. */
@Service
@ConditionalOnProperty("ratelimiter.geographic.enabled")
public class CountryRuleService {

    private final SavedMap<CountryRule> saved;
    private final RateLimiterService limiter;
    // The first match wins
    private volatile List<CountryRule> rules = List.of();

    public CountryRuleService(SharedStore store, ObjectMapper json, RateLimiterService limiter) {
        this.saved = new SavedMap<>(store, json, "geographic:rules", CountryRule.class);
        this.limiter = limiter;
    }

    @PostConstruct
    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void refresh() {
        saved.reload();
        sort();
    }

    private void sort() {
        rules = saved.values().values().stream()
            .sorted(Comparator.comparing(CountryRule::priority).reversed().thenComparing(CountryRule::id)).toList();
    }

    public List<CountryRule> list() {
        return List.copyOf(rules);
    }

    public void add(CountryRule rule) {
        if (rule.limits() == null || !rule.limits().makesSense()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A rule needs limits with a capacity, a refill rate and a window of at least 1");
        }
        CountryRule named = rule.id() == null ? rule.withId(UUID.randomUUID().toString()) : rule;
        saved.put(named.id(), named);
        sort();
    }

    public boolean remove(String id) {
        boolean removed = saved.remove(id);
        sort();
        return removed;
    }

    List<CountryRule> rulesFor(CallerLocation location) {
        Instant now = Instant.now();
        return rules.stream().filter(rule -> rule.covers(location, now)).toList();
    }

    /** Counts the request if a rule covers it. Otherwise the normal limits are in charge. */
    public Optional<CountryRuleResponse> check(RateLimitRequest request, HttpServletRequest http, String callerAddress) {
        if (rules.isEmpty()) {
            return Optional.empty();
        }
        String key = request.getKey();
        CallerLocation location = locate(request.getClientInfo(), http::getHeader, callerAddress);
        return rulesFor(location).stream().filter(rule -> rule.covers(key)).findFirst().map(rule -> {
            // Every country has its own counter
            String place = "geo:" + location.countryCode() + ":" + location.complianceZone();
            return new CountryRuleResponse(key, request.getTokens(),
                limiter.check(place + ":" + key, request.getTokens(), rule.limits()), location, place, rule.limits());
        });
    }

    static CallerLocation locate(RateLimitRequest.ClientInfo client, UnaryOperator<String> header, String callerAddress) {
        Map<String, String> sent = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (client != null && client.getHeaders() != null) {
            sent.putAll(client.getHeaders());
        }
        CallerLocation location = CallerLocation.fromHeaders(name -> {
            String value = header.apply(name); // the CDN in front of this server knows better than the body
            String found = value == null || value.isBlank() ? sent.get(name) : value;
            return found == null || found.isBlank() ? null : found.trim();
        });
        if (location == null && client != null) {
            location = CallerLocation.of(client.getCountryCode(), client.getRegion(), client.getCity(),
                client.getTimezone(), "CLIENT_INFO");
        }
        boolean named = client != null && client.getSourceIP() != null && !client.getSourceIP().isBlank();
        return location != null ? location : CallerLocation.fromAddress(named ? client.getSourceIP().trim() : callerAddress);
    }
}
