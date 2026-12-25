package io.sentinelflow.models;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComplianceZoneTest {

    @Test
    void appliesToItsCountriesInAnyCase() {
        assertTrue(ComplianceZone.GDPR.appliesTo("de"));
        assertFalse(ComplianceZone.GDPR.appliesTo("US"));
        assertFalse(ComplianceZone.GDPR.appliesTo(null));
    }
}
