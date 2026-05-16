package io.sentinelflow.monitoring;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Gives every request ids that are in all its log lines and in the answer, so one can be found by the other. A caller
 * that has its own ids can send them along, except for the span, which is this request alone.
 */
@Component
@Order(1)
public class RequestIdFilter extends OncePerRequestFilter {

    // Goes into the log and into a header of the answer, so nothing that could end a line
    private static final Pattern USABLE = Pattern.compile("[a-zA-Z0-9-]{1,128}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlation = sentOrNew(request.getHeader("X-Correlation-ID"));
        String trace = sentOrNew(request.getHeader("X-Trace-ID"));
        String span = newId().substring(0, 8);
        response.setHeader("X-Correlation-ID", correlation);
        response.setHeader("X-Trace-ID", trace);
        response.setHeader("X-Span-ID", span);
        try (var _ = MDC.putCloseable("correlationId", correlation);
             var _ = MDC.putCloseable("traceId", trace);
             var _ = MDC.putCloseable("spanId", span)) {
            chain.doFilter(request, response);
        }
    }

    private static String sentOrNew(String sent) {
        return sent != null && USABLE.matcher(sent).matches() ? sent : newId();
    }

    /** Nothing secret, so it needs no secure random source, for which all requests would have to queue. */
    private static String newId() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new UUID(random.nextLong(), random.nextLong()).toString();
    }
}
