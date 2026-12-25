package io.sentinelflow.security;

import java.time.Instant;

/**
 * An API key made in the dashboard. Only the hash of the secret is stored.
 *
 * @param hint the first and last characters, to recognise the secret by
 */
public record ApiKey(String id, String name, String hint, String hash, Instant createdAt, Instant expiresAt,
                     boolean enabled) {

    boolean usableAt(Instant now) {
        return enabled && (expiresAt == null || now.isBefore(expiresAt));
    }
}
