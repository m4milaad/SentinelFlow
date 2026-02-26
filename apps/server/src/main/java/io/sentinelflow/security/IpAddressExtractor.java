package io.sentinelflow.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

@Component
public class IpAddressExtractor {

    /**
     * Returns the client IP address.
     * Forwarded headers are not read here because any client can send them. Behind a trusted proxy, set
     * server.forward-headers-strategy=native: Tomcat then applies them only for requests from internal addresses.
     */
    public String getClientIpAddress(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}
