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

    /**
     * For limits that give tokens back at a steady rate. {@code free} is what is left after this check in
     * thousandths of a token, {@code pausedMs} how long nothing comes back because the clock was set back.
     */
    static LimitResult ofRate(boolean allowed, int tokens, int capacity, double free, double tokensPerSecond,
                              long pausedMs) {
        long wait = 0;
        if (!allowed && tokens > 0) {
            wait = tokens > capacity ? -1 : after(pausedMs, timeFor(tokens * 1000.0 - free, tokensPerSecond));
        }
        return new LimitResult(allowed, capacity, Math.max(0, (int) (free / 1000)), wait,
            after(pausedMs, timeFor(capacity * 1000.0 - free, tokensPerSecond)));
    }

    /** -1 (never) stays, and a limit that misses nothing need not wait for the clock. */
    private static long after(long pausedMs, long wait) {
        return wait > 0 ? wait + pausedMs : wait;
    }

    private static long timeFor(double thousandths, double tokensPerSecond) {
        if (thousandths <= 0) {
            return 0;
        }
        return tokensPerSecond > 0 ? (long) Math.ceil(thousandths / tokensPerSecond) : -1;
    }
}
