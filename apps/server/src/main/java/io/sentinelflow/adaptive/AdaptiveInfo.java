package io.sentinelflow.adaptive;

import java.time.Instant;

/**
 * Part of the answer to a check whose limits were raised or lowered.
 *
 * @param nextEvaluationIn an ISO 8601 duration such as PT5M
 */
public record AdaptiveInfo(AdaptiveStatus.Limits originalLimits, AdaptiveStatus.Limits currentLimits,
                           String adaptationReason, Instant adjustmentTimestamp, String nextEvaluationIn) {
}
