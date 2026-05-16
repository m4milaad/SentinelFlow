package io.sentinelflow.monitoring;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestIdFilterTest {

    private static final String UUID_FORMAT = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final Map<String, String> logged = new HashMap<>();

    private void send(String correlation, String trace) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (correlation != null) {
            request.addHeader("X-Correlation-ID", correlation);
        }
        if (trace != null) {
            request.addHeader("X-Trace-ID", trace);
        }
        request.addHeader("X-Span-ID", "from-the-caller");
        new RequestIdFilter().doFilter(request, response, (_, _) -> logged.putAll(MDC.getCopyOfContextMap()));
    }

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void keepsTheIdsOfTheCallerButNotItsSpan() throws Exception {
        MDC.put("other", "stays");
        send("order-17", "4bf92f3577b34da6a3ce929d0e0e4736");
        assertEquals("order-17", response.getHeader("X-Correlation-ID"));
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", response.getHeader("X-Trace-ID"));
        assertEquals("order-17", logged.get("correlationId"));
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", logged.get("traceId"));
        assertTrue(response.getHeader("X-Span-ID").matches("[0-9a-f]{8}"));
        assertEquals(response.getHeader("X-Span-ID"), logged.get("spanId"));
        assertEquals(Map.of("other", "stays"), MDC.getCopyOfContextMap());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "a\r\nSet-Cookie: x=1", "a\n", "a b", "<script>", "ü",
        "0123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789"})
    void makesUpIdsInsteadOfUsingUnsafeOnes(String sent) throws Exception {
        send(sent, sent);
        assertTrue(response.getHeader("X-Correlation-ID").matches(UUID_FORMAT));
        assertTrue(response.getHeader("X-Trace-ID").matches(UUID_FORMAT));
        assertNotEquals(response.getHeader("X-Correlation-ID"), response.getHeader("X-Trace-ID"));
        assertEquals(response.getHeader("X-Correlation-ID"), logged.get("correlationId"));
    }

    @Test
    void aFailedRequestLeavesNoIdsBehind() {
        assertThrows(ServletException.class, () -> new RequestIdFilter().doFilter(new MockHttpServletRequest(), response,
            (_, _) -> {
                throw new ServletException("test");
            }));
        assertNull(MDC.get("correlationId"));
    }
}
