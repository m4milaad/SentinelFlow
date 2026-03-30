package io.sentinelflow.platform.web;

/**
 * Minimal error response for client-facing API failures.
 */
public record ApiErrorResponse(String error) {
}
