package io.sentinelflow.geo;

import io.sentinelflow.ratelimit.LimitResult;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.ratelimit.api.RateLimitResponse;

/** The answer to a check that a country rule decided. */
public class CountryRuleResponse extends RateLimitResponse {

    public record AppliedLimits(int capacity, int refillRate, String algorithm) {}

    /** The same as the fields around it, in the form that clients of version 1 read. */
    public record GeoInfo(String detectedCountry, String detectedRegion, String detectedCity,
                          ComplianceZone complianceZone, String appliedRule, AppliedLimits appliedLimits,
                          String detectionSource, boolean vpnOrProxy, String fallbackReason) {}

    private final CallerLocation geoLocation;
    private final String appliedRule;
    private final RateLimitConfig appliedLimits;

    CountryRuleResponse(String key, int tokens, LimitResult result, CallerLocation location, String appliedRule,
                        RateLimitConfig limits) {
        super(key, tokens, result);
        this.geoLocation = location;
        this.appliedRule = appliedRule;
        this.appliedLimits = limits;
    }

    public CallerLocation getGeoLocation() {
        return geoLocation;
    }

    /** @return the country and its zone, like geo:DE:GDPR */
    public String getAppliedRule() {
        return appliedRule;
    }

    public RateLimitConfig getAppliedLimits() {
        return appliedLimits;
    }

    /** @return always null. Without a rule the normal answer is sent */
    public String getFallbackReason() {
        return null;
    }

    public GeoInfo getGeoInfo() {
        return new GeoInfo(geoLocation.countryName(), geoLocation.region(), geoLocation.city(),
            geoLocation.complianceZone(), appliedRule, new AppliedLimits(appliedLimits.getCapacity(),
            appliedLimits.getRefillRate(), appliedLimits.getAlgorithm().name()), geoLocation.detectionSource(),
            geoLocation.vpnOrProxy(), null);
    }
}
