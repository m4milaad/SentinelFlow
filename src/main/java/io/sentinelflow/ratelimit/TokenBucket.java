package io.sentinelflow.ratelimit;

public class TokenBucket implements RateLimiter {

    private final int capacity;
    private final int refillRate;
    private long lastRefillTime;
    private double currentTokens;


    public TokenBucket(int capacity, int refillRate) {
        this.currentTokens = capacity;
        this.capacity = capacity;
        this.lastRefillTime = System.currentTimeMillis();
        this.refillRate = refillRate;
    }

    @Override
    public int getCurrentTokens() {
        refill();
        return (int) currentTokens;
    }

    @Override
    public int getCapacity() {
        return capacity;
    }

    @Override
    public long getLastRefillTime() {
        return lastRefillTime;
    }

    @Override
    public int getRefillRate() {
        return refillRate;
    }

    @Override
    public synchronized LimitResult check(int tokens, boolean charge) {
        refill();
        boolean allowed = tokens > 0 && tokens <= currentTokens;
        if (allowed && charge) {
            currentTokens -= tokens;
        }
        return LimitResult.ofRate(allowed, tokens, capacity, currentTokens, refillRate);
    }

    private synchronized void refill() {
        if (refillRate <= 0 || currentTokens >= capacity) {
            return;
        }

        long currentTime = System.currentTimeMillis();
        long timeSinceLastRefill = currentTime - lastRefillTime;
        if (timeSinceLastRefill <= 0) {
            return;
        }

        double tokensToAdd = timeSinceLastRefill / 1000.0 * refillRate;
        currentTokens = Math.min(capacity, currentTokens + tokensToAdd);
        lastRefillTime = currentTime;
    }
}
