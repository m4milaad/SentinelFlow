package io.sentinelflow.geo;

import java.util.Set;

/** Countries that share a data protection law, so one rule can cover them. */
public enum ComplianceZone {
    /** The EU with Iceland, Liechtenstein and Norway. */
    GDPR("AT", "BE", "BG", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FR", "GR", "HR", "HU", "IE", "IS", "IT", "LI",
        "LT", "LU", "LV", "MT", "NL", "NO", "PL", "PT", "RO", "SE", "SI", "SK"),
    /** California. */
    CCPA("US-CA"),
    PIPEDA("CA"),
    LGPD("BR"),
    PDPA_SG("SG"),
    DPA_UK("GB"),
    NONE;

    private final Set<String> places;

    ComplianceZone(String... places) {
        this.places = Set.of(places);
    }

    /** @param region may be null. Only some senders know it, like CloudFront with CA for California */
    static ComplianceZone of(String country, String region) {
        for (ComplianceZone zone : values()) {
            if (zone.places.contains(country) || zone.places.contains(country + "-" + region)) {
                return zone;
            }
        }
        return NONE;
    }
}
