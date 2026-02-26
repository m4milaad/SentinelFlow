package io.sentinelflow.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class IpAddressExtractorTest {

    private final IpAddressExtractor ipAddressExtractor = new IpAddressExtractor();

    @Test
    public void ignoresHeadersThatAnyClientCanSend() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");
        for (String header : new String[] {"X-Forwarded-For", "X-Real-IP", "Proxy-Client-IP", "Forwarded"}) {
            request.addHeader(header, "127.0.0.1");
        }

        assertEquals("10.0.0.1", ipAddressExtractor.getClientIpAddress(request));
    }
}
