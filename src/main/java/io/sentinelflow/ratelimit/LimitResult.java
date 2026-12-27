package io.sentinelflow.ratelimit;

/**
 * The answer to one check.
 *
 * @param allowed      whether the tokens were available
 * @param limit        capacity of the limit that decides
 * @param remaining    whole tokens left after this check
 * @param retryAfterMs how long to wait before the same request can pass: 0 when allowed, -1 when it never can
 * @param resetAfterMs how long until the limit is unused again, -1 when never
 * @param wouldBlock   allowed only because the limit is in test mode
 */
public record LimitResult(boolean allowed, int limit, int remaining, long retryAfterMs, long resetAfterMs,
                          boolean wouldBlock) {

    public LimitResult(boolean allowed, int limit, int remaining, long retryAfterMs, long resetAfterMs) {
        this(allowed, limit, remaining, retryAfterMs, resetAfterMs, false);
    }

    /** The same answer for a limit in test mode: nothing is refused. */
    LimitResult inTestMode() {
        return new LimitResult(true, limit, remaining, 0, resetAfterMs, !allowed);
    }

    static LimitResult allowed(int limit) {
        return new LimitResult(true, limit, limit, 0, 0);
    }

    static LimitResult refused(int limit, long retryAfterMs) {
        return new LimitResult(false, limit, 0, retryAfterMs, retryAfterMs);
    }

    /** For limits that give tokens back at a steady rate. {@code free} is what is left after this check. */
    static LimitResult ofRate(boolean allowed, int tokens, int capacity, double free, double tokensPerSecond) {
        long wait = 0;
        if (!allowed && tokens > 0) {
            wait = tokens > capacity ? -1 : timeFor(tokens - free, tokensPerSecond);
        }
        return new LimitResult(allowed, capacity, Math.max(0, (int) free), wait, timeFor(capacity - free, tokensPerSecond));
    }

    private static long timeFor(double tokens, double tokensPerSecond) {
        if (tokens <= 0) {
            return 0;
        }
        return tokensPerSecond > 0 ? (long) Math.ceil(tokens / tokensPerSecond * 1000) : -1;
    }
}
