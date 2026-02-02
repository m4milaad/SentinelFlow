package io.sentinelflow.ratelimit;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** People search these lines and their fields in the log, so they are part of what the server promises. */
class ViolationLogTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(RateLimiterService.class);
    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private final RateLimiterService limiter = new RateLimiterService(2, 1);

    @BeforeEach
    void listen() {
        logger.setLevel(Level.INFO);
        log.start();
        logger.addAppender(log);
    }

    @AfterEach
    void stop() {
        logger.detachAppender(log);
        logger.setLevel(null);
        MDC.clear();
    }

    private List<String> lines() {
        return log.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void aRefusedRequestHasOneLineWithFields() {
        MDC.put("correlationId", "order-17");
        assertTrue(limiter.isAllowed("shop:1", 2));
        assertEquals(List.of(), lines(), "nothing to tell about an allowed request");
        assertFalse(limiter.isAllowed("shop:1", 1));

        ILoggingEvent line = log.list.getFirst();
        assertEquals(Level.WARN, line.getLevel());
        assertTrue(line.getFormattedMessage().startsWith(
            "Rate limit VIOLATED: key=shop:1, tokens_requested=1, available_tokens=0, capacity=2, refill_rate=1, violations=1"));
        assertEquals(Map.of("correlationId", "order-17", "rate_limit_violation", "true", "rate_limit_key", "shop:1",
            "rate_limit_tokens_requested", "1", "rate_limit_available_tokens", "0"), line.getMDCPropertyMap());
        assertNull(MDC.get("rate_limit_key"));
    }

    @Test
    void aFloodIsNotAFloodOfLines() {
        for (int i = 0; i < 100; i++) {
            limiter.isAllowed("flood", 2);
        }
        limiter.isAllowed("other", 3);
        assertEquals(2, lines().size(), lines().toString());
        assertTrue(lines().getFirst().contains("key=flood"));
        assertTrue(lines().getLast().contains("key=other"));
    }

    @Test
    void saysWhichRequestMadeNoSense() {
        assertFalse(limiter.isAllowed("shop:1", 0));
        assertEquals(List.of("Invalid token request: key=shop:1, tokens=0"), lines());
    }
}
