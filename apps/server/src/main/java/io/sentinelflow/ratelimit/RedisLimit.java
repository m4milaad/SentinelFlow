package io.sentinelflow.ratelimit;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.ArrayList;
import java.util.List;

/**
 * One limit whose state is in Redis under {@code key}.
 */
record RedisLimit(String key, RateLimitAlgorithm algorithm, int capacity, double tokensPerSecond, long windowMs,
                  double weight) {

    private static final RedisScript<List<Object>> SCRIPT = RedisScriptResultTypes.load("scripts/check-limits.lua");
    private static final int VALUES_PER_LIMIT = 5;

    RedisLimit(String key, RateLimitAlgorithm algorithm, int capacity, double tokensPerSecond, double weight) {
        this(key, algorithm, capacity, tokensPerSecond, algorithm.windowMs(null), weight);
    }

    /** Checks the limits in one step inside Redis. On a Redis Cluster their keys must share a hash tag. */
    static GroupResult check(RedisTemplate<String, Object> redis, List<RedisLimit> limits, CombinationLogic logic,
                       int tokens, boolean charge) {
        List<Object> arguments = new ArrayList<>(List.of(tokens, charge ? 1 : 0, switch (logic) {
            case ALL_MUST_PASS, HIERARCHICAL_AND, PRIORITY_BASED -> 1;
            case ANY_CAN_PASS -> 2;
            case WEIGHTED_AVERAGE -> 3;
        }));
        for (RedisLimit limit : limits) {
            arguments.add(switch (limit.algorithm) {
                case TOKEN_BUCKET -> 1;
                case SLIDING_WINDOW -> 2;
                case FIXED_WINDOW -> 3;
                case LEAKY_BUCKET -> 4;
                case COMPOSITE -> throw new IllegalArgumentException("A composite is several limits");
            });
            arguments.addAll(List.of(limit.capacity, limit.tokensPerSecond, limit.windowMs, limit.weight));
        }

        List<Object> reply = redis.execute(SCRIPT, limits.stream().map(RedisLimit::key).toList(), arguments.toArray());
        if (reply == null || reply.size() != 1 + limits.size() * VALUES_PER_LIMIT) {
            throw new IllegalStateException("Unexpected reply from Redis");
        }
        List<Long> values = reply.stream().map(value -> ((Number) value).longValue()).toList();
        List<GroupResult.Part> parts = new ArrayList<>();
        for (int i = 0; i < limits.size(); i++) {
            int at = 1 + i * VALUES_PER_LIMIT;
            RedisLimit limit = limits.get(i);
            parts.add(new GroupResult.Part(values.get(at) == 1, limit.capacity, values.get(at + 1).intValue(),
                values.get(at + 2).intValue(), values.get(at + 3), values.get(at + 4), limit.weight));
        }
        return GroupResult.of(logic, values.getFirst() == 1, parts);
    }
}
