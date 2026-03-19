package io.sentinelflow.security.abuse;

import io.sentinelflow.adaptive.TrafficChange;

/** A key gets far more traffic than usual. */
public record AnomalyEvent(String key, TrafficChange change) {
}
