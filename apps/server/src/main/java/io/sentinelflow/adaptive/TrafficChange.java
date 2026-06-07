package io.sentinelflow.adaptive;

/**
 * How the latest traffic of a key compares to its usual traffic, in tokens per second with traffic.
 *
 * @param score by how many standard deviations it is higher. Negative if it is lower
 */
public record TrafficChange(double now, double usual, double score) {

    /** Less traffic than usual is never a problem. */
    public String severity() {
        if (score < 3) {
            return "NONE";
        }
        return score < 4 ? "LOW" : score < 5 ? "MEDIUM" : score < 6 ? "HIGH" : "CRITICAL";
    }

    public String type() {
        return score < 3 ? "NONE" : score > 5 ? "SPIKE" : "SUSTAINED_HIGH";
    }
}
