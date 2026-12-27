package io.sentinelflow.ratelimit;

import org.springframework.data.redis.core.RedisTemplate;

import java.util.concurrent.CompletableFuture;

/**
 * Redis-based distributed leaky bucket implementation.
 * Requests are answered at once, so nothing waits in a queue: a level rises with every accepted token
 * and drains at the leak rate. maxQueueTimeMs is informational here.
 */
public class RedisLeakyBucket extends RedisRateLimiter {

    private final String key;
    private final double leakRatePerSecond;
    private final long maxQueueTimeMs;
    private final RedisTemplate<String, Object> redisTemplate;

    public RedisLeakyBucket(String key, int queueCapacity, double leakRatePerSecond,
                            long maxQueueTimeMs, RedisTemplate<String, Object> redisTemplate) {
        this("leaky_bucket:" + key + ":meta", redisTemplate, queueCapacity, leakRatePerSecond, maxQueueTimeMs);
    }

    /** Uses {@code redisKey} as is, for callers that manage their own key names. */
    RedisLeakyBucket(String redisKey, RedisTemplate<String, Object> redisTemplate, int queueCapacity,
                     double leakRatePerSecond, long maxQueueTimeMs) {
        super(redisTemplate, new RedisLimit(redisKey, RateLimitAlgorithm.LEAKY_BUCKET, queueCapacity,
            leakRatePerSecond, 1));
        this.key = redisKey;
        this.leakRatePerSecond = leakRatePerSecond;
        this.maxQueueTimeMs = maxQueueTimeMs;
        this.redisTemplate = redisTemplate;
    }

    /**
     * Convenience constructor with default max queue time.
     */
    public RedisLeakyBucket(String key, int queueCapacity, double leakRatePerSecond,
                            RedisTemplate<String, Object> redisTemplate) {
        this(key, queueCapacity, leakRatePerSecond, 5000, redisTemplate);
    }

    /**
     * Get the exact leak rate as a double.
     */
    public double getLeakRatePerSecond() {
        return leakRatePerSecond;
    }

    /**
     * Get the maximum queue time in milliseconds.
     */
    public long getMaxQueueTimeMs() {
        return maxQueueTimeMs;
    }

    /**
     * Get the current level of the bucket.
     */
    public int getQueueSize() {
        return getCapacity() - getCurrentTokens();
    }

    /**
     * How long it takes until a new request has leaked out.
     *
     * @return Estimated wait time in milliseconds, or -1 if it would be rejected
     */
    public long getEstimatedWaitTime(int tokens) {
        if (tokens <= 0) {
            return 0;
        }
        int size = getQueueSize();
        return size + tokens > getCapacity() ? -1 : (long) ((size + tokens) / leakRatePerSecond * 1000);
    }

    /**
     * {@link #tryConsume} for callers that want a future. It is answered at once.
     */
    public CompletableFuture<Boolean> enqueueRequest(int tokens) {
        return CompletableFuture.completedFuture(tryConsume(tokens));
    }

    /**
     * Clear all queued requests (admin operation).
     * Useful for testing or emergency situations.
     */
    public void clearQueue() {
        redisTemplate.delete(key);
    }
}
