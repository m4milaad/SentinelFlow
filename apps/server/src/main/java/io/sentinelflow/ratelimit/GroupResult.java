package io.sentinelflow.ratelimit;

import java.util.Comparator;
import java.util.List;

/**
 * The answer to a check of several limits together.
 *
 * @param overall the answer for the group
 * @param parts   the single limits, in the order they were given
 */
public record GroupResult(LimitResult overall, List<Part> parts) {

    public GroupResult {
        parts = List.copyOf(parts);
    }

    /**
     * @param hasRoom whether this limit alone would allow the request
     * @param before  tokens left before the check
     * @param after   tokens left after it
     */
    public record Part(boolean hasRoom, int capacity, int before, int after, long retryAfterMs, long resetAfterMs,
                       double weight) {
    }

    static GroupResult of(CombinationLogic logic, boolean allowed, List<Part> parts) {
        Part deciding = deciding(logic, parts, Comparator.comparingInt(Part::after).reversed());
        long retryAfterMs = allowed ? 0 : deciding(logic, parts,
            Comparator.comparingLong(part -> part.retryAfterMs() < 0 ? Long.MAX_VALUE : part.retryAfterMs())).retryAfterMs();
        return new GroupResult(new LimitResult(allowed, deciding.capacity(), deciding.after(), retryAfterMs,
            deciding.resetAfterMs()), parts);
    }

    /** Lets the limits agree one after the other in this order and returns the one that makes it enough. */
    private static Part deciding(CombinationLogic logic, List<Part> parts, Comparator<Part> order) {
        double total = parts.stream().mapToDouble(Part::weight).sum();
        double weight = 0;
        int count = 0;
        List<Part> sorted = parts.stream().sorted(order).toList();
        for (Part part : sorted) {
            count++;
            weight += part.weight();
            if (logic.isEnough(count, parts.size(), weight, total)) {
                return part;
            }
        }
        return sorted.getLast();
    }
}
