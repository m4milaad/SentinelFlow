package io.sentinelflow.adaptive;

import io.sentinelflow.security.abuse.AnomalyEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Detects anomalies in traffic patterns using statistical methods
 */
@Component
public class AnomalyDetector {
    
    private static final Logger logger = LoggerFactory.getLogger(AnomalyDetector.class);
    
    // Tokens per second of each key, one entry per second that had requests
    private final Map<String, List<Double>> recentRates = new ConcurrentHashMap<>();
    private final ApplicationEventPublisher eventPublisher;
    
    private static final int BASELINE_WINDOW = 1000; // Number of data points for baseline
    private static final int MIN_BASELINE = 100; // Data points needed before anything is judged
    private static final int CURRENT_WINDOW = 10; // Latest data points, compared with the ones before
    private static final double Z_SCORE_THRESHOLD = 3.0; // 3-sigma rule
    private static final double MIN_ABUSE_FACTOR = 3.0; // Only rates this far above normal count as abuse
    private static final long IDLE_MS = TimeUnit.HOURS.toMillis(1);

    /** Tokens requested in the second that is still running. */
    private static class CurrentSecond {
        long second;
        double tokens;
    }

    private final Map<String, CurrentSecond> currentSeconds = new ConcurrentHashMap<>();
    
    public AnomalyDetector() {
        this(null);
    }

    @Autowired
    public AnomalyDetector(@Autowired(required = false) ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    /**
     * Count a request. When a second is over, its rate is compared with what is normal for the key
     * and an {@link AnomalyEvent} is published if it is far too high.
     */
    public void recordRequest(String key, int tokens) {
        recordRequest(key, tokens, System.currentTimeMillis() / 1000);
    }

    void recordRequest(String key, int tokens, long second) {
        double[] finished = {-1};
        currentSeconds.compute(key, (k, current) -> {
            CurrentSecond next = current != null ? current : new CurrentSecond();
            if (next.second != second) {
                finished[0] = current != null ? current.tokens : -1;
                next.second = second;
                next.tokens = 0;
            }
            next.tokens += tokens;
            return next;
        });
        if (finished[0] >= 0) {
            try {
                recordTrafficRate(key, finished[0]);
                reportAbuse(key);
            } catch (RuntimeException e) {
                logger.error("Anomaly detection failed for key {}", key, e); // must not fail the rate limit check
            }
        }
    }

    private void reportAbuse(String key) {
        AnomalyScore score = detectAnomalies(key);
        TrafficStats current = getCurrentStats(key);
        TrafficStats baseline = getBaselineStats(key);
        if (eventPublisher == null || !score.isAnomaly() || current == null || baseline == null
                || current.mean < baseline.mean * MIN_ABUSE_FACTOR) {
            return;
        }
        // Forget the abusive seconds, or they would become the new normal and keep triggering
        List<Double> rates = recentRates.get(key);
        if (rates != null) {
            synchronized (rates) {
                rates.subList(Math.max(0, rates.size() - CURRENT_WINDOW), rates.size()).clear();
            }
        }
        eventPublisher.publishEvent(new AnomalyEvent(this, key, score));
    }

    @Scheduled(fixedDelay = 600_000)
    void forgetIdleKeys() {
        long cutoff = (System.currentTimeMillis() - IDLE_MS) / 1000;
        currentSeconds.forEach((key, current) -> {
            if (current.second < cutoff) {
                clearBaseline(key);
            }
        });
    }

    /**
     * Record traffic rate for anomaly detection
     */
    public void recordTrafficRate(String key, double rate) {
        List<Double> rates = recentRates.computeIfAbsent(key, k -> new ArrayList<>());
        
        synchronized (rates) {
            rates.add(rate);
            
            // Keep only recent data
            if (rates.size() > BASELINE_WINDOW) {
                rates.remove(0);
            }
        }
    }
    
    /**
     * Detect anomalies for a key
     */
    public AnomalyScore detectAnomalies(String key) {
        TrafficStats current = getCurrentStats(key);
        TrafficStats baseline = getBaselineStats(key);
        
        if (baseline == null || current == null) {
            return AnomalyScore.builder()
                .isAnomaly(false)
                .severity("NONE")
                .type("NONE")
                .confidence(0.0)
                .zScore(0.0)
                .build();
        }
        
        double zScore = calculateZScore(current, baseline);
        boolean isAnomaly = Math.abs(zScore) > Z_SCORE_THRESHOLD;
        
        String severity = calculateSeverity(zScore);
        String type = classifyAnomalyType(current, baseline, zScore);
        double confidence = Math.min(Math.abs(zScore) / Z_SCORE_THRESHOLD, 1.0);
        
        if (isAnomaly) {
            logger.warn("Anomaly detected for key {}: type={}, severity={}, z-score={}", 
                       key, type, severity, zScore);
        }
        
        AnomalyScore score = AnomalyScore.builder()
            .isAnomaly(isAnomaly)
            .severity(severity)
            .type(type)
            .confidence(confidence)
            .zScore(zScore)
            .build();

        return score;
    }
    
    /**
     * Get current traffic statistics
     */
    private TrafficStats getCurrentStats(String key) {
        List<Double> rates = recentRates.get(key);
        if (rates == null || rates.isEmpty()) {
            return null;
        }
        
        synchronized (rates) {
            // Use the last data points for current stats
            int startIndex = Math.max(0, rates.size() - CURRENT_WINDOW);
            List<Double> recent = rates.subList(startIndex, rates.size());
            
            double mean = recent.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
            double stdDev = calculateStdDev(recent, mean);
            
            return new TrafficStats(mean, stdDev);
        }
    }
    
    /** What is normal for the key. Leaves out the current window, which would hide a spike in its own baseline. */
    private TrafficStats getBaselineStats(String key) {
        List<Double> rates = recentRates.get(key);
        if (rates == null) {
            return null;
        }
        synchronized (rates) {
            if (rates.size() < MIN_BASELINE + CURRENT_WINDOW) {
                return null;
            }
            List<Double> earlier = rates.subList(0, rates.size() - CURRENT_WINDOW);
            double mean = earlier.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
            return new TrafficStats(mean, calculateStdDev(earlier, mean));
        }
    }

    /**
     * Calculate z-score for anomaly detection
     */
    private double calculateZScore(TrafficStats current, TrafficStats baseline) {
        // Very steady traffic has almost no deviation, and any change would look extreme
        double stdDev = Math.max(baseline.stdDev, Math.max(1.0, baseline.mean * 0.1));
        
        return (current.mean - baseline.mean) / stdDev;
    }
    
    /**
     * Calculate standard deviation
     */
    private double calculateStdDev(List<Double> values, double mean) {
        if (values.isEmpty()) {
            return 0.0;
        }
        
        double variance = values.stream()
            .mapToDouble(value -> Math.pow(value - mean, 2))
            .average()
            .orElse(0.0);
        
        return Math.sqrt(variance);
    }
    
    /**
     * Calculate severity based on z-score
     */
    private String calculateSeverity(double zScore) {
        double absZ = Math.abs(zScore);
        
        if (absZ < Z_SCORE_THRESHOLD) {
            return "NONE";
        } else if (absZ < 4.0) {
            return "LOW";
        } else if (absZ < 5.0) {
            return "MEDIUM";
        } else if (absZ < 6.0) {
            return "HIGH";
        } else {
            return "CRITICAL";
        }
    }
    
    /**
     * Classify type of anomaly
     */
    private String classifyAnomalyType(TrafficStats current, TrafficStats baseline, double zScore) {
        if (Math.abs(zScore) < Z_SCORE_THRESHOLD) {
            return "NONE";
        }
        
        // Positive z-score means current rate is higher than baseline
        if (zScore > Z_SCORE_THRESHOLD) {
            if (zScore > 5.0) {
                return "SPIKE";
            } else {
                return "SUSTAINED_HIGH";
            }
        } else {
            // Negative z-score means current rate is lower than baseline
            if (zScore < -5.0) {
                return "DROP";
            } else {
                return "SUSTAINED_LOW";
            }
        }
    }
    
    /**
     * Clear baseline for a key
     */
    public void clearBaseline(String key) {
        currentSeconds.remove(key);
        recentRates.remove(key);
    }
    
    /**
     * Traffic statistics holder
     */
    private static class TrafficStats {
        final double mean;
        final double stdDev;
        
        TrafficStats(double mean, double stdDev) {
            this.mean = mean;
            this.stdDev = stdDev;
        }
    }
}
