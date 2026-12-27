package io.sentinelflow.ratelimit;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Leaky bucket rate limiter implementation.
 * Enforces constant output rate through request queuing and processing.
 * Provides traffic shaping with predictable processing rates regardless of input bursts.
 */
public class LeakyBucket implements RateLimiter {
    
    private final int queueCapacity;
    private final double leakRatePerSecond;
    private final long maxQueueTimeMs;
    private final BlockingQueue<QueuedRequest> requestQueue;
    private final AtomicLong lastLeakTime;
    private ScheduledExecutorService leakExecutor; // only started for enqueueRequest()
    private double level; // tokens accepted by tryConsume() that have not leaked out yet
    private long levelTime = System.currentTimeMillis();
    private volatile boolean shutdown = false;
    
    /**
     * Represents a queued request waiting to be processed.
     */
    private static class QueuedRequest {
        final CompletableFuture<Boolean> future;
        final long enqueuedTime;
        final int tokens;
        
        QueuedRequest(int tokens) {
            this.future = new CompletableFuture<>();
            this.enqueuedTime = System.currentTimeMillis();
            this.tokens = tokens;
        }
    }
    
    /**
     * Create a new leaky bucket with specified parameters.
     * 
     * @param queueCapacity Maximum number of requests that can be queued
     * @param leakRatePerSecond Rate at which requests are processed (tokens per second)
     */
    public LeakyBucket(int queueCapacity, double leakRatePerSecond) {
        this(queueCapacity, leakRatePerSecond, 5000); // Default 5 second max queue time
    }
    
    /**
     * Create a new leaky bucket with specified parameters.
     * 
     * @param queueCapacity Maximum number of requests that can be queued
     * @param leakRatePerSecond Rate at which requests are processed (tokens per second)
     * @param maxQueueTimeMs Maximum time a request can wait in queue before timing out
     */
    public LeakyBucket(int queueCapacity, double leakRatePerSecond, long maxQueueTimeMs) {
        this.queueCapacity = queueCapacity;
        this.leakRatePerSecond = leakRatePerSecond;
        this.maxQueueTimeMs = maxQueueTimeMs;
        this.requestQueue = new LinkedBlockingQueue<>();
        this.lastLeakTime = new AtomicLong(System.currentTimeMillis());
    }

    /**
     * Answers at once: the level rises with every accepted token and drains at the leak rate.
     */
    @Override
    public synchronized LimitResult check(int tokens, boolean charge) {
        leak();
        double used = requestQueue.size() + level;
        boolean allowed = tokens > 0 && !shutdown && used + tokens <= queueCapacity;
        if (allowed && charge) {
            level += tokens;
            used += tokens;
        }
        return LimitResult.ofRate(allowed, tokens, queueCapacity, queueCapacity - used, leakRatePerSecond);
    }

    private void leak() {
        long now = System.currentTimeMillis();
        level = Math.max(0, level - Math.max(0, now - levelTime) / 1000.0 * leakRatePerSecond);
        levelTime = now;
    }

    @Override
    public synchronized int getCurrentTokens() {
        // For leaky bucket, return the free space
        leak();
        return Math.max(0, queueCapacity - requestQueue.size() - (int) Math.ceil(level));
    }
    
    @Override
    public int getCapacity() {
        return queueCapacity;
    }
    
    @Override
    public int getRefillRate() {
        // Return leak rate as integer for interface compatibility
        return (int) Math.ceil(leakRatePerSecond);
    }
    
    @Override
    public long getLastRefillTime() {
        return lastLeakTime.get();
    }
    
    /**
     * Get the leak rate in requests per second.
     */
    public double getLeakRatePerSecond() {
        return leakRatePerSecond;
    }
    
    /**
     * Get the maximum queue wait time in milliseconds.
     */
    public long getMaxQueueTimeMs() {
        return maxQueueTimeMs;
    }
    
    /**
     * Get the current queue size.
     */
    public int getQueueSize() {
        return requestQueue.size();
    }
    
    /**
     * Start the leak processing task.
     */
    private synchronized void startLeakProcessing() {
        if (leakExecutor != null || shutdown) {
            return;
        }
        lastLeakTime.set(System.currentTimeMillis());
        leakExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "LeakyBucket-Leak");
            t.setDaemon(true);
            return t;
        });

        // Calculate interval based on leak rate for smooth processing
        long intervalMs = Math.max(10, (long) (1000 / leakRatePerSecond / 10)); // Process 10x per token interval
        
        leakExecutor.scheduleWithFixedDelay(
            this::processLeakage,
            0,
            intervalMs,
            TimeUnit.MILLISECONDS
        );
        
        // Also schedule timeout cleanup
        leakExecutor.scheduleWithFixedDelay(
            this::cleanupTimedOutRequests,
            1000, // Start after 1 second
            1000, // Run every second
            TimeUnit.MILLISECONDS
        );
    }
    
    /**
     * Process queued requests at the configured leak rate.
     */
    private void processLeakage() {
        if (shutdown || requestQueue.isEmpty()) {
            return;
        }
        
        long currentTime = System.currentTimeMillis();
        long lastLeak = lastLeakTime.get();
        long timeSinceLastLeak = currentTime - lastLeak;
        
        // Calculate how many tokens we can process based on elapsed time
        double tokensToProcess = timeSinceLastLeak / 1000.0 * leakRatePerSecond;
        
        if (tokensToProcess >= 1.0) {
            int tokensProcessed = 0;
            int maxTokens = (int) Math.floor(tokensToProcess);
            
            // Process requests from queue
            while (tokensProcessed < maxTokens && !requestQueue.isEmpty()) {
                QueuedRequest request = requestQueue.poll();
                if (request != null) {
                    tokensProcessed += request.tokens;
                    request.future.complete(true);
                }
            }
            
            if (tokensProcessed > 0) {
                lastLeakTime.set(currentTime);
            }
        }
    }
    
    /**
     * Clean up requests that have been in the queue too long.
     */
    private void cleanupTimedOutRequests() {
        if (shutdown) {
            return;
        }
        
        long currentTime = System.currentTimeMillis();
        
        // Check for timed out requests at the front of the queue
        while (!requestQueue.isEmpty()) {
            QueuedRequest request = requestQueue.peek();
            if (request != null && (currentTime - request.enqueuedTime) > maxQueueTimeMs) {
                requestQueue.poll();
                request.future.complete(false); // Timeout
            } else {
                break; // Queue is ordered by time, so we can stop here
            }
        }
    }
    
    /**
     * Shutdown the leaky bucket and clean up resources.
     */
    public synchronized void shutdown() {
        shutdown = true;
        if (leakExecutor == null) {
            return;
        }
        leakExecutor.shutdown();
        
        // Complete any remaining requests with false
        while (!requestQueue.isEmpty()) {
            QueuedRequest request = requestQueue.poll();
            if (request != null) {
                request.future.complete(false);
            }
        }
        
        try {
            if (!leakExecutor.awaitTermination(1, TimeUnit.SECONDS)) {
                leakExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            leakExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
    
    /**
     * Asynchronously enqueue a request for processing.
     * This is the intended way to use the leaky bucket for true asynchronous operation.
     * 
     * @param tokens Number of tokens to consume
     * @return CompletableFuture that completes when the request is processed or times out
     */
    public CompletableFuture<Boolean> enqueueRequest(int tokens) {
        if (tokens <= 0 || shutdown) {
            return CompletableFuture.completedFuture(false);
        }
        
        // Check queue capacity
        if (requestQueue.size() >= queueCapacity) {
            return CompletableFuture.completedFuture(false);
        }
        
        startLeakProcessing();
        QueuedRequest request = new QueuedRequest(tokens);
        if (requestQueue.offer(request)) {
            return request.future;
        } else {
            return CompletableFuture.completedFuture(false);
        }
    }
}