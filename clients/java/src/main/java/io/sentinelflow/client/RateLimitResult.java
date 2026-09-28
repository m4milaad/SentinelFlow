package io.sentinelflow.client;

import java.time.Duration;

/**
 * @param allowed    whether to go on with the call
 * @param checked    false when the server gave no answer, so {@code allowed} is only the configured fallback
 * @param limit      the size of the limit, null if unknown
 * @param remaining  how much is left of it, null if unknown
 * @param retryAfter when to try again, null if unknown or if the call is allowed
 */
public record RateLimitResult(boolean allowed, boolean checked, Long limit, Long remaining, Duration retryAfter) {
}
