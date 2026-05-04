package io.sentinelflow.geo;

import io.sentinelflow.platform.WildcardPatternMatcher;
import io.sentinelflow.ratelimit.RateLimitConfig;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Limits for callers from some countries. What is not set matches everything. Redis holds it in this form, so the
 * names must stay.
 *
 * @param countryCode one country, or use countries for several
 * @param region      as the CDN sends it. Cloudflare sends the continent, like EU
 * @param priority    the highest one wins
 */
public record CountryRule(String id, String name, String keyPattern, String countryCode, List<String> countries,
                          String region, ComplianceZone complianceZone, RateLimitConfig limits, Integer priority,
                          @JsonDeserialize(using = UtcTime.class) Instant validFrom,
                          @JsonDeserialize(using = UtcTime.class) Instant validUntil, Boolean enabled) {

    public CountryRule {
        countries = countries == null ? List.of() : List.copyOf(countries);
        if (priority == null) {
            priority = 0;
        }
        if (enabled == null) {
            enabled = true;
        }
    }

    CountryRule withId(String newId) {
        return new CountryRule(newId, name, keyPattern, countryCode, countries, region, complianceZone, limits, priority,
            validFrom, validUntil, enabled);
    }

    boolean covers(String key) {
        return keyPattern == null || WildcardPatternMatcher.matches(key, keyPattern);
    }

    boolean covers(CallerLocation location, Instant now) {
        return enabled
            && (validFrom == null || !now.isBefore(validFrom)) && (validUntil == null || !now.isAfter(validUntil))
            && (countryCode == null || countryCode.equalsIgnoreCase(location.countryCode()))
            && (countries.isEmpty() || countries.stream().anyMatch(location.countryCode()::equalsIgnoreCase))
            && (region == null || region.equalsIgnoreCase(location.region()))
            && (complianceZone == null || complianceZone == location.complianceZone());
    }

    /** Version 2.1 and older saved times without a zone. They count as UTC. */
    static class UtcTime extends ValueDeserializer<Instant> {
        @Override
        public Instant deserialize(JsonParser parser, DeserializationContext context) {
            String text = parser.getString();
            try {
                var time = DateTimeFormatter.ISO_DATE_TIME.parseBest(text, Instant::from, LocalDateTime::from);
                return time instanceof LocalDateTime local ? local.toInstant(ZoneOffset.UTC) : Instant.from(time);
            } catch (DateTimeException e) {
                return (Instant) context.handleWeirdStringValue(Instant.class, text, "not a date and time");
            }
        }
    }
}
