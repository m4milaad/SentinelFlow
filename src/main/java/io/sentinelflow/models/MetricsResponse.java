package io.sentinelflow.models;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;
import java.util.HashMap;

public class MetricsResponse {
    private final Map<String, KeyMetrics> keyMetrics;
    private final boolean redisConnected;
    private final long totalAllowedRequests;
    private final long totalDeniedRequests;
    private final long totalWouldBlockRequests;

    public MetricsResponse(Map<String, KeyMetrics> keyMetrics, boolean redisConnected, long totalAllowedRequests,
                           long totalDeniedRequests) {
        this(keyMetrics, redisConnected, totalAllowedRequests, totalDeniedRequests, 0);
    }

    @JsonCreator
    public MetricsResponse(@JsonProperty("keyMetrics") Map<String, KeyMetrics> keyMetrics, 
                          @JsonProperty("redisConnected") boolean redisConnected, 
                          @JsonProperty("totalAllowedRequests") long totalAllowedRequests, 
                          @JsonProperty("totalDeniedRequests") long totalDeniedRequests,
                          @JsonProperty("totalWouldBlockRequests") long totalWouldBlockRequests) {
        this.keyMetrics = keyMetrics != null ? new HashMap<>(keyMetrics) : new HashMap<>();
        this.redisConnected = redisConnected;
        this.totalAllowedRequests = totalAllowedRequests;
        this.totalDeniedRequests = totalDeniedRequests;
        this.totalWouldBlockRequests = totalWouldBlockRequests;
    }

    public Map<String, KeyMetrics> getKeyMetrics() {
        return new HashMap<>(keyMetrics);
    }

    public boolean isRedisConnected() {
        return redisConnected;
    }

    public long getTotalAllowedRequests() {
        return totalAllowedRequests;
    }

    public long getTotalDeniedRequests() {
        return totalDeniedRequests;
    }

    /** Allowed only because their limit is in test mode. Also counted as allowed. */
    public long getTotalWouldBlockRequests() {
        return totalWouldBlockRequests;
    }

    public static class KeyMetrics {
        private final long allowedRequests;
        private final long deniedRequests;
        private final long lastAccessTime;
        private final long wouldBlockRequests;

        public KeyMetrics(long allowedRequests, long deniedRequests, long lastAccessTime) {
            this(allowedRequests, deniedRequests, lastAccessTime, 0);
        }

        @JsonCreator
        public KeyMetrics(@JsonProperty("allowedRequests") long allowedRequests, 
                         @JsonProperty("deniedRequests") long deniedRequests, 
                         @JsonProperty("lastAccessTime") long lastAccessTime,
                         @JsonProperty("wouldBlockRequests") long wouldBlockRequests) {
            this.allowedRequests = allowedRequests;
            this.deniedRequests = deniedRequests;
            this.lastAccessTime = lastAccessTime;
            this.wouldBlockRequests = wouldBlockRequests;
        }

        public long getAllowedRequests() {
            return allowedRequests;
        }

        public long getDeniedRequests() {
            return deniedRequests;
        }

        public long getWouldBlockRequests() {
            return wouldBlockRequests;
        }

        public long getLastAccessTime() {
            return lastAccessTime;
        }
    }
}