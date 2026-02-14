package io.sentinelflow.ratelimit.api;

import java.util.List;

/**
 * Response model for listing all admin keys.
 */
public class AdminKeysResponse {
    private final List<AdminKeyStats> keys;
    private final int totalKeys;
    private final int activeKeys;

    public AdminKeysResponse(List<AdminKeyStats> keys) {
        this.keys = List.copyOf(keys);
        this.totalKeys = keys.size();
        this.activeKeys = (int) keys.stream().filter(AdminKeyStats::isActive).count();
    }

    public List<AdminKeyStats> getKeys() {
        return keys;
    }

    public int getTotalKeys() {
        return totalKeys;
    }

    public int getActiveKeys() {
        return activeKeys;
    }
}