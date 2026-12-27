package io.sentinelflow.ratelimit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LimitResultTest {

    @ParameterizedTest
    @EnumSource(RateLimitAlgorithm.class)
    void everyAlgorithmSaysWhatIsLeftAndHowLongToWait(RateLimitAlgorithm algorithm) {
        RateLimiter limiter = InMemoryRateLimiterBackend.createRateLimiter(new RateLimitConfig(4, 2, 60_000, algorithm));
        int limit = algorithm == RateLimitAlgorithm.COMPOSITE ? 2 : 4; // its window holds half the capacity

        LimitResult first = limiter.check(1, true);
        assertTrue(first.allowed());
        assertEquals(limit, first.limit());
        assertEquals(limit - 1, first.remaining());
        assertEquals(0, first.retryAfterMs());
        assertTrue(first.resetAfterMs() > 0, first.toString());

        assertEquals(limit - 1, limiter.check(1, false).remaining()); // looking takes nothing
        assertEquals(0, limiter.check(limit - 1, true).remaining());

        LimitResult refused = limiter.check(1, true);
        long longest = algorithm == RateLimitAlgorithm.FIXED_WINDOW ? 60_000 : 1001;
        assertFalse(refused.allowed());
        assertTrue(refused.retryAfterMs() > 0 && refused.retryAfterMs() <= longest, refused.toString());

        assertEquals(-1, limiter.check(5, true).retryAfterMs()); // more than it ever holds
    }

    @Test
    void theWaitIsLongEnough() throws InterruptedException {
        for (RateLimitAlgorithm algorithm : List.of(RateLimitAlgorithm.TOKEN_BUCKET, RateLimitAlgorithm.LEAKY_BUCKET,
                RateLimitAlgorithm.SLIDING_WINDOW, RateLimitAlgorithm.COMPOSITE)) {
            RateLimiter limiter = InMemoryRateLimiterBackend.createRateLimiter(new RateLimitConfig(4, 5, 60_000, algorithm));
            assertTrue(limiter.check(2, true).allowed());
            limiter.check(2, true);
            LimitResult refused = limiter.check(1, true);
            assertFalse(refused.allowed());
            Thread.sleep(refused.retryAfterMs() + 5);
            assertTrue(limiter.check(1, true).allowed(), algorithm.name());
        }
    }

    @Test
    void aGroupReportsTheLimitThatDecides() {
        GroupResult.Part small = new GroupResult.Part(false, 2, 0, 0, 500, 900, 1);
        GroupResult.Part never = new GroupResult.Part(false, 1, 1, 1, -1, 100, 1);
        GroupResult.Part big = new GroupResult.Part(true, 100, 90, 90, 0, 300, 1);

        assertEquals(new LimitResult(false, 2, 0, 500, 900),
            GroupResult.of(CombinationLogic.ALL_MUST_PASS, false, List.of(big, small)).overall());
        assertEquals(-1, GroupResult.of(CombinationLogic.ALL_MUST_PASS, false, List.of(small, never)).overall().retryAfterMs());
        assertEquals(500, GroupResult.of(CombinationLogic.ANY_CAN_PASS, false, List.of(never, small)).overall().retryAfterMs());
        assertEquals(new LimitResult(true, 100, 90, 0, 300),
            GroupResult.of(CombinationLogic.ANY_CAN_PASS, true, List.of(small, big)).overall());
        // One of two equal weights is half, one of three is not
        assertEquals(500, GroupResult.of(CombinationLogic.WEIGHTED_AVERAGE, false, List.of(never, small))
            .overall().retryAfterMs());
        assertEquals(-1, GroupResult.of(CombinationLogic.WEIGHTED_AVERAGE, false, List.of(never, small, never))
            .overall().retryAfterMs());
    }

    @Test
    void testModeLetsEverythingPassAndSaysSo() {
        RateLimiterService service = new RateLimiterService();
        RateLimitConfig config = new RateLimitConfig(2, 1, 60_000, RateLimitAlgorithm.FIXED_WINDOW, true);

        assertFalse(service.check("tested", 2, config).wouldBlock());
        LimitResult over = service.check("tested", 1, config);
        assertTrue(over.allowed());
        assertTrue(over.wouldBlock());
        assertEquals(0, over.remaining());

        // Enforcing it keeps what was used
        assertFalse(service.check("tested", 1, new RateLimitConfig(2, 1, 60_000, RateLimitAlgorithm.FIXED_WINDOW)).allowed());
        service.shutdown();
    }
}
