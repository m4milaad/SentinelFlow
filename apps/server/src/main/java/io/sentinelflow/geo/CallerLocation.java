package io.sentinelflow.geo;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Where a caller is, as told by the headers of a CDN. Nothing is looked up, so without such headers it is unknown.
 *
 * @param countryCode two letters, LOCAL for a private address, or UNKNOWN
 * @param vpnOrProxy  always false, it is not detected
 */
public record CallerLocation(String countryCode, String countryName, String region, String city, String timezone,
                             ComplianceZone complianceZone, String detectionSource, boolean vpnOrProxy) {

    /** Header names of one sender. The first one that names a country is used for everything. */
    private record Sender(String name, String country, String region, String city, String timezone) {
        Stream<String> headers() {
            return Stream.of(country, region, city, timezone).filter(header -> !header.isEmpty());
        }
    }

    private static final List<Sender> SENDERS = List.of(
        new Sender("CDN_HEADER_CLOUDFLARE", "CF-IPCountry", "CF-IPContinent", "CF-IPCity", "CF-Timezone"),
        new Sender("CDN_HEADER_AWS", "CloudFront-Viewer-Country", "CloudFront-Viewer-Country-Region", "", ""),
        new Sender("CDN_HEADER_AZURE", "X-MS-Country-Code", "", "", ""),
        new Sender("CDN_HEADER_GENERIC", "X-Country-Code", "X-Region", "X-City", "X-Timezone"),
        new Sender("CDN_HEADER_GENERIC", "X-Country", "X-Region", "X-City", "X-Timezone"),
        new Sender("CDN_HEADER_GENERIC", "X-GeoIP-Country", "X-Region", "X-City", "X-Timezone"));

    static final List<String> HEADERS = SENDERS.stream().flatMap(Sender::headers).distinct().toList();

    // It becomes part of a key in Redis, so not any text. Cloudflare sends T1 for Tor
    private static final Pattern COUNTRY = Pattern.compile("[A-Z][A-Z0-9](-[A-Z0-9]{1,3})?");

    /** @return null if no header names a country */
    static CallerLocation fromHeaders(UnaryOperator<String> header) {
        for (Sender sender : SENDERS) {
            CallerLocation location = of(header.apply(sender.country), read(header, sender.region),
                read(header, sender.city), read(header, sender.timezone), sender.name);
            if (location != null) {
                return location;
            }
        }
        return null;
    }

    private static String read(UnaryOperator<String> header, String name) {
        return name.isEmpty() ? null : header.apply(name);
    }

    /** @return null if this is no country */
    static CallerLocation of(String country, String region, String city, String timezone, String source) {
        String code = country == null ? "" : country.trim().toUpperCase(Locale.ROOT);
        if (!COUNTRY.matcher(code).matches() || "XX".equals(code)) { // XX is how a CDN says unknown
            return null;
        }
        String name = Locale.of("", code.substring(0, 2)).getDisplayCountry(Locale.ENGLISH);
        return new CallerLocation(code, name, region, city, timezone, ComplianceZone.of(code, region), source, false);
    }

    static CallerLocation fromAddress(String address) {
        return isPrivate(address)
            ? new CallerLocation("LOCAL", "Local Network", "LOCAL", null, null, ComplianceZone.NONE, "IP_RANGE_LOCAL", false)
            : new CallerLocation("UNKNOWN", "Unknown", "UNKNOWN", null, null, ComplianceZone.NONE, "UNKNOWN", false);
    }

    private static boolean isPrivate(String address) {
        try {
            InetAddress ip = InetAddress.ofLiteral(address == null ? "" : address);
            return ip.isLoopbackAddress() || ip.isSiteLocalAddress()
                || ip instanceof Inet6Address && (ip.getAddress()[0] & 0xfe) == 0xfc; // fc00::/7
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
