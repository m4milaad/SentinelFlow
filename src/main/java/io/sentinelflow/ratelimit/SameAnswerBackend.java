package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.CompositeRateLimitConfig.LimitDefinition;

import java.util.List;

/**
 * Gives every request the same answer. Stands in for Redis when a failure should allow or block everything.
 */
record SameAnswerBackend(boolean allow) implements RateLimiterBackend {

    private LimitResult answer(int capacity) {
        return allow ? LimitResult.allowed(capacity) : LimitResult.refused(capacity, SentinelFlowService.RETRY_MS);
    }

    @Override
    public RateLimiter getRateLimiter(String key, RateLimitConfig config) {
        return new RateLimiter() {
            @Override
            public LimitResult check(int tokens, boolean charge) {
                return answer(config.getCapacity());
            }

            @Override
            public int getCurrentTokens() {
                return answer(config.getCapacity()).remaining();
            }

            @Override
            public int getCapacity() {
                return config.getCapacity();
            }

            @Override
            public int getRefillRate() {
                return config.getRefillRate();
            }

            @Override
            public long getLastRefillTime() {
                return System.currentTimeMillis();
            }
        };
    }

    @Override
    public GroupResult check(String key, int tokens, List<LimitDefinition> limits, CombinationLogic logic) {
        return GroupResult.of(logic, allow, limits.stream().map(limit -> {
            LimitResult answer = answer(limit.getCapacity());
            return new GroupResult.Part(allow, answer.limit(), answer.remaining(), answer.remaining(),
                answer.retryAfterMs(), answer.resetAfterMs(), limit.getWeight());
        }).toList());
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public boolean remove(String key) {
        return false;
    }

    @Override
    public void clear() {
        // Nothing is stored
    }

    @Override
    public int getActiveCount() {
        return 0;
    }
}
