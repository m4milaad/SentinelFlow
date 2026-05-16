package io.sentinelflow.monitoring;

import java.util.Map;

/**
 * What this instance counted since it started.
 *
 * @param keyMetrics              the keys of the last hour
 * @param totalWouldBlockRequests over a limit in test mode, and therefore also in the allowed ones
 */
public record MetricsResponse(Map<String, KeyMetrics> keyMetrics, boolean redisConnected, long totalAllowedRequests,
                              long totalDeniedRequests, long totalWouldBlockRequests) {

    public MetricsResponse {
        keyMetrics = Map.copyOf(keyMetrics);
    }

    /** @param lastAccessTime in milliseconds since 1970 */
    public record KeyMetrics(long allowedRequests, long deniedRequests, long lastAccessTime, long wouldBlockRequests) {}
}
