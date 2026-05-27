package io.sentinelflow.alerts;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Posts alerts to Slack, Discord or any other web address.
 * Someone with a login types that address, so it must not open a way to servers behind the firewall.
 */
@Component
public class AlertSender {

    /** Not sent. The message is for the person who set up the alert and never contains the address. */
    public static class AlertException extends Exception {
        private static final long serialVersionUID = 1L;

        AlertException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final boolean allowPrivateAddresses;
    private final ObjectMapper json;

    public AlertSender(@Value("${ratelimiter.alerts.allow-private-addresses:false}") boolean allowPrivateAddresses,
                       ObjectMapper json) {
        this.allowPrivateAddresses = allowPrivateAddresses;
        this.json = json;
    }

    /** @return the address, when alerts may be sent there */
    URI check(String url) throws AlertException {
        URI address;
        try {
            address = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new AlertException("This is not a web address", e);
        }
        boolean http = allowPrivateAddresses && "http".equalsIgnoreCase(address.getScheme());
        if (!http && !"https".equalsIgnoreCase(address.getScheme())) {
            throw new AlertException("The address must start with https://", null);
        }
        if (address.getHost() == null || address.getUserInfo() != null) {
            throw new AlertException("This is not a web address", null);
        }
        try {
            for (InetAddress ip : InetAddress.getAllByName(address.getHost())) {
                if (!allowPrivateAddresses && !isPublic(ip)) {
                    throw new AlertException("Alerts can only be sent to public addresses", null);
                }
            }
        } catch (UnknownHostException e) {
            throw new AlertException("There is no server named " + address.getHost(), e);
        }
        return address;
    }

    /**
     * Checks the address again each time, as its name can point elsewhere by now. If it changes between this check
     * and the connection, the other server still needs a valid certificate for the name. Redirects are not followed.
     */
    void send(String url, String event, String text) throws AlertException {
        URI address = check(url);
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body(address.getHost(), event, text))))
            .build();
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            response.body().close(); // not read, as it could be endless
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                throw new AlertException(address.getHost() + " answered " + status, null);
            }
        } catch (IOException e) {
            throw new AlertException(address.getHost() + " could not be reached", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AlertException("Stopped while sending", e);
        }
    }

    /** Names in the text come from callers. They must not be able to notify a whole channel. */
    static Map<String, Object> body(String host, String event, String text) {
        String name = host.toLowerCase(Locale.ROOT);
        if (isOrBelow(name, "discord.com") || isOrBelow(name, "discordapp.com")) {
            return Map.of("content", text, "allowed_mentions", Map.of("parse", List.of()));
        }
        if (isOrBelow(name, "slack.com") || isOrBelow(name, "slack-gov.com")) {
            return Map.of("text", text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
        }
        return Map.of("text", text, "event", event, "at", Instant.now().toString());
    }

    private static boolean isOrBelow(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    static boolean isPublic(InetAddress ip) {
        if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress() || ip.isSiteLocalAddress()
                || ip.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = ip.getAddress();
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        if (bytes.length == 4) {
            return !(first == 0 || first >= 240
                || first == 100 && second >= 64 && second < 128 // shared by customers of a provider
                || first == 192 && second == 0 && bytes[2] == 0
                || first == 198 && (second == 18 || second == 19));
        }
        // Only 2000::/3 is public. 2002::/16 and 2001::/32 can wrap a private IPv4 address
        return (first & 0xe0) == 0x20 && !(first == 0x20 && second == 0x02)
            && !(first == 0x20 && second == 0x01 && bytes[2] == 0 && bytes[3] == 0);
    }
}
