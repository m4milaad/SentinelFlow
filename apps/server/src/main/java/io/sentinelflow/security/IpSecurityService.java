package io.sentinelflow.security;

import org.springframework.security.util.matcher.InetAddressMatcher;
import org.springframework.security.util.matcher.InetAddressMatchers;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import jakarta.annotation.PostConstruct;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides which caller addresses the lists let in. The blacklist wins, and an empty whitelist lets every address in.
 * Entries are addresses, ranges such as {@code 10.0.0.0/8}, or other text that must match exactly. Nothing is ever
 * looked up by name.
 */
@Service
public class IpSecurityService {

    // Only these forms are read as addresses; anything else stays plain text, so a wider parser cannot widen a whitelist
    private static final String DOTTED =
            "((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)";
    private static final Pattern IPV4 = Pattern.compile(DOTTED);
    // Every way to write one, such as ::FFFF:1.2.3.4, or the blacklist could be walked around
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:]*:([0-9a-fA-F]*|" + DOTTED + ")");

    /** One list, parsed once. {@code source} tells whether the configuration has a new list since. */
    private record Rules(List<String> source, Set<String> texts, Set<InetAddress> addresses,
                         List<InetAddressMatcher> ranges) {

        static Rules of(List<String> source) {
            Set<InetAddress> addresses = new HashSet<>();
            List<InetAddressMatcher> ranges = new ArrayList<>();
            for (String entry : source) {
                if (entry.contains("/")) {
                    ranges.add(InetAddressMatchers.fromIpAddress(entry));
                } else {
                    InetAddress address = literal(entry);
                    if (address != null) {
                        addresses.add(address);
                    }
                }
            }
            return new Rules(source, new HashSet<>(source), addresses, ranges);
        }

        /** @param address null when {@code text} is not an address, which no range covers */
        boolean covers(String text, InetAddress address) {
            return texts.contains(text) || address != null
                && (addresses.contains(address) || ranges.stream().anyMatch(range -> range.matches(address)));
        }
    }

    private final SecurityConfiguration securityConfiguration;
    private volatile Rules whitelist = Rules.of(List.of());
    private volatile Rules blacklist = Rules.of(List.of());

    public IpSecurityService(SecurityConfiguration securityConfiguration) {
        this.securityConfiguration = securityConfiguration;
    }

    /** A wrong range stops the start instead of every later request. */
    @PostConstruct
    void checkRanges() {
        whitelist();
        blacklist();
    }

    /**
     * Checks an address against the blacklist and the whitelist.
     *
     * @param ipAddress the address of the caller
     * @return false for a blank address, a blacklisted one, or one that a non-empty whitelist does not cover
     */
    public boolean isIpAllowed(String ipAddress) {
        if (!StringUtils.hasText(ipAddress)) {
            return false;
        }
        Rules denied = blacklist();
        Rules allowed = whitelist();
        if (denied.source().isEmpty() && allowed.source().isEmpty()) {
            return true;
        }
        InetAddress address = literal(ipAddress);
        return !denied.covers(ipAddress, address)
            && (allowed.source().isEmpty() || allowed.covers(ipAddress, address));
    }

    // For the list it was built from, equals is only a reference check. An invalid range throws on every request
    private Rules whitelist() {
        List<String> configured = securityConfiguration.getIp().getWhitelist();
        Rules rules = whitelist;
        if (!rules.source().equals(configured)) {
            rules = Rules.of(configured);
            whitelist = rules;
        }
        return rules;
    }

    private Rules blacklist() {
        List<String> configured = securityConfiguration.getIp().getBlacklist();
        Rules rules = blacklist;
        if (!rules.source().equals(configured)) {
            rules = Rules.of(configured);
            blacklist = rules;
        }
        return rules;
    }

    /** The address that {@code text} writes out, or null. Never asks a name server. */
    private static InetAddress literal(String text) {
        if (!IPV4.matcher(text).matches() && !IPV6.matcher(text).matches()) {
            return null;
        }
        try {
            return InetAddress.ofLiteral(text);
        } catch (IllegalArgumentException e) {
            return null; // the right characters in an impossible order
        }
    }
}
