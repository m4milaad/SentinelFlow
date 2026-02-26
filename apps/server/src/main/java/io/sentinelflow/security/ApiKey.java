package io.sentinelflow.security;

import io.sentinelflow.platform.WildcardPatternMatcher;

import java.time.Instant;
import java.util.List;

/**
 * An API key made in the dashboard. Only the hash of the secret is stored.
 *
 * @param hint     the first and last characters, to recognise the secret by
 * @param patterns the rate limit keys it may be used for, such as "shop:*". Empty = every key
 */
public record ApiKey(String id, String name, String hint, String hash, Instant createdAt, Instant expiresAt,
                     boolean enabled, List<String> patterns) {

    public ApiKey {
        patterns = patterns != null ? List.copyOf(patterns) : List.of(); // null in keys stored by older versions
    }

    boolean allows(String rateLimitKey) {
        return patterns.isEmpty()
            || patterns.stream().anyMatch(pattern -> WildcardPatternMatcher.matches(rateLimitKey, pattern));
    }

    boolean usableAt(Instant now) {
        return enabled && (expiresAt == null || now.isBefore(expiresAt));
    }
}
