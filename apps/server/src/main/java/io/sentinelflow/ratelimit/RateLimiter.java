package io.sentinelflow.ratelimit;

/**
 * One limit, or several that count as one. What every implementation promises:
 *
 * <ul>
 * <li>{@code tokens <= 0} is only a look: refused, changes nothing, retryAfterMs 0.</li>
 * <li>A refused check changes nothing.</li>
 * <li>retryAfterMs is 0 if allowed, -1 if the request can never pass, otherwise waiting that long is enough.</li>
 * <li>A clock that is set back gives nothing back.</li>
 * </ul>
 */
public interface RateLimiter {

    /**
     * Attempts to consume the specified number of tokens.
     *
     * @param tokens Number of tokens to consume
     * @return true if tokens were successfully consumed, false otherwise
     */
    default boolean tryConsume(int tokens) {
        return check(tokens, true).allowed();
    }

    /**
     * Checks for tokens and says how much is left and how long to wait.
     *
     * @param charge whether to take the tokens when they are available, or only to look
     */
    LimitResult check(int tokens, boolean charge);

    /** Whole tokens that are available now. */
    default int getCurrentTokens() {
        return check(0, false).remaining();
    }

    /** The most it can ever allow in one request. */
    int getCapacity();

    /** How much is taken, for carrying it over to a changed limit. */
    default int getUsed() {
        return getCapacity() - getCurrentTokens();
    }

    /** Whether forgetting it would give nothing back. */
    default boolean isUnused() {
        return check(0, false).resetAfterMs() == 0;
    }
}
