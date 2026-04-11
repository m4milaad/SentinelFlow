package io.sentinelflow.history;

import io.sentinelflow.security.IpAddressExtractor;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.UriUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Records every change a signed-in person makes. One filter instead of a line in each endpoint, so a new endpoint
 * cannot be forgotten. Runs after Spring Security, so refused requests do not get here.
 */
public class ChangeLogFilter extends OncePerRequestFilter {

    private static final Set<String> READING = Set.of(
        HttpMethod.GET.name(), HttpMethod.HEAD.name(), HttpMethod.OPTIONS.name());
    /** These change no settings. */
    private static final Set<String> NO_CHANGES = Set.of("/admin/auth/token", "/api/ratelimit/check",
        "/api/ratelimit/gateway", "/api/ratelimit/adaptive/health");
    /** Load test headers may carry a login for the tested service. Anyone who knows the address of an alert can post there. */
    private static final List<String> SECRETS = List.of("password", "secret", "apiKey", "headers", "authorization", "url");
    private static final int MAX_BODY = 16 * 1024;

    private final ChangeLog changeLog;
    private final IpAddressExtractor addresses;
    private final ObjectMapper json;

    public ChangeLogFilter(ChangeLog changeLog, IpAddressExtractor addresses, ObjectMapper json) {
        this.changeLog = changeLog;
        this.addresses = addresses;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return READING.contains(request.getMethod()) || NO_CHANGES.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication user = SecurityContextHolder.getContext().getAuthentication();
        if (user == null || user instanceof AnonymousAuthenticationToken) {
            chain.doFilter(request, response);
            return;
        }
        ContentCachingRequestWrapper body = new ContentCachingRequestWrapper(request, MAX_BODY);
        boolean finished = false;
        try {
            chain.doFilter(body, response);
            finished = true;
        } finally {
            int status = finished ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
            // A refused change changed nothing. A failed one may have
            if (status < 400 || status >= 500) {
                String query = request.getQueryString();
                String path = request.getRequestURI() + (query != null ? "?" + query : "");
                changeLog.record(new ChangeLog.Change(Instant.now(), user.getName(),
                    addresses.getClientIpAddress(request), request.getMethod(), decoded(path), status,
                    withoutSecrets(body.getContentAsByteArray())));
            }
        }
    }

    private static String decoded(String path) {
        try {
            return UriUtils.decode(path, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return path;
        }
    }

    private JsonNode withoutSecrets(byte[] body) {
        if (body.length == 0) {
            return null;
        }
        try {
            JsonNode sent = json.readTree(body);
            for (String secret : SECRETS) {
                for (JsonNode parent : sent.findParents(secret)) {
                    ((ObjectNode) parent).put(secret, "(hidden)");
                }
            }
            return sent;
        } catch (JacksonException e) {
            return null; // cut off at MAX_BODY, or not JSON
        }
    }
}
