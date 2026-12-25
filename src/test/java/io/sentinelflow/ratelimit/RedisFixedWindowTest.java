package io.sentinelflow.ratelimit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisFixedWindowTest {

    @Test
    void theRemainingTimeIsWithinTheWindow() {
        long remaining = new RedisFixedWindow("key", 10, 1, 60_000, null).getWindowTimeRemaining();

        assertTrue(remaining > 0 && remaining <= 60_000, "Remaining: " + remaining);
    }
}
