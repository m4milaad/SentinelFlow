package io.sentinelflow.geo;

import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.ratelimit.LimitResult;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.ratelimit.api.RateLimitRequest;
import io.sentinelflow.ratelimit.api.RateLimitRequest.ClientInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CountryRuleTest {

    private final ObjectMapper json = JsonMapper.builder().build();
    private final InMemorySharedStore store = new InMemorySharedStore();
    private final RateLimiterService limiter = mock(RateLimiterService.class);
    private final CountryRuleService service = new CountryRuleService(store, json, limiter);

    private CountryRule rule(String fields) {
        return json.readValue("{\"limits\":{\"capacity\":5,\"refillRate\":1}," + fields + "}", CountryRule.class);
    }

    private static CallerLocation from(String country, String region) {
        return CallerLocation.of(country, region, null, null, "test");
    }

    private static CallerLocation locate(ClientInfo client, String address, String... headers) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        for (int i = 0; i < headers.length; i += 2) {
            request.addHeader(headers[i], headers[i + 1]);
        }
        return CountryRuleService.locate(client, request::getHeader, address);
    }

    @ParameterizedTest
    @CsvSource({
        "CF-IPCountry, CDN_HEADER_CLOUDFLARE", "CloudFront-Viewer-Country, CDN_HEADER_AWS",
        "X-MS-Country-Code, CDN_HEADER_AZURE", "X-Country-Code, CDN_HEADER_GENERIC",
        "X-Country, CDN_HEADER_GENERIC", "x-geoip-country, CDN_HEADER_GENERIC"
    })
    void readsTheCountryFromEveryKnownHeader(String header, String source) {
        CallerLocation location = locate(null, "8.8.8.8", header, " de ");
        assertEquals("DE", location.countryCode());
        assertEquals("Germany", location.countryName());
        assertEquals(ComplianceZone.GDPR, location.complianceZone());
        assertEquals(source, location.detectionSource());
    }

    @Test
    void takesEverythingFromTheFirstSenderThatKnowsTheCountry() {
        CallerLocation location = locate(null, null, "CF-IPCountry", "XX", "CF-IPCity", "Nowhere",
            "CloudFront-Viewer-Country", "US", "CloudFront-Viewer-Country-Region", "CA", "X-Country", "FR");
        assertEquals(new CallerLocation("US", "United States", "CA", null, null, ComplianceZone.CCPA, "CDN_HEADER_AWS", false),
            location);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "127.0.0.1, LOCAL", "10.1.2.3, LOCAL", "172.16.0.1, LOCAL", "172.32.0.1, UNKNOWN", "192.168.1.1, LOCAL",
        "::1, LOCAL", "fd00::1, LOCAL", "2001:db8::1, UNKNOWN", "8.8.8.8, UNKNOWN", "fc-host.example, UNKNOWN", "-, UNKNOWN"
    })
    void withoutHeadersOnlyPrivateAddressesAreKnown(String address, String country) {
        assertEquals(country, locate(null, address).countryCode());
    }

    @Test
    void aBackendCanNameTheLocationOfItsCaller() {
        ClientInfo client = new ClientInfo("10.0.0.1", "BR", "SA");
        assertEquals("BR", locate(client, "8.8.8.8").countryCode());
        client.setHeaders(Map.of("cf-ipcountry", "SE"));
        assertEquals("SE", locate(client, "8.8.8.8").countryCode());
        assertEquals("JP", locate(client, "8.8.8.8", "CF-IPCountry", "JP").countryCode(), "the CDN in front wins");
        assertEquals("LOCAL", locate(new ClientInfo("10.0.0.1"), "8.8.8.8").countryCode());
    }

    @ParameterizedTest
    @CsvSource({"X", "DEU", "'D:E'", "'DE*'", "''", "1A"})
    void textThatIsNoCountryNeverReachesAKey(String header) {
        assertEquals("UNKNOWN", locate(null, "8.8.8.8", "CF-IPCountry", header).countryCode());
    }

    @Test
    void everythingThatIsSetMustMatch() {
        Instant now = Instant.parse("2026-06-10T12:00:00Z");
        CallerLocation berlin = from("DE", "EU");
        assertTrue(rule("\"name\":\"all\"").covers(berlin, now));
        assertTrue(rule("\"countryCode\":\"de\",\"region\":\"eu\",\"complianceZone\":\"GDPR\"").covers(berlin, now));
        assertFalse(rule("\"countryCode\":\"DE\",\"region\":\"NA\"").covers(berlin, now));
        assertFalse(rule("\"complianceZone\":\"CCPA\"").covers(berlin, now));
        assertTrue(rule("\"countries\":[\"FR\",\"de\"]").covers(berlin, now));
        assertFalse(rule("\"countries\":[\"FR\",\"IT\"]").covers(berlin, now));
        assertFalse(rule("\"enabled\":false").covers(berlin, now));
        assertFalse(rule("\"region\":\"EU\"").covers(from("DE", null), now));
        assertTrue(rule("\"keyPattern\":\"api:*\"").covers("api:1"));
        assertFalse(rule("\"keyPattern\":\"api:*\"").covers("web:1"));
    }

    @Test
    void aRuleCanStartAndEnd() {
        CallerLocation berlin = from("DE", null);
        // Without a zone, as version 2.1 saved it, and with one
        CountryRule rule = rule("\"validFrom\":\"2026-06-10T12:00:00\",\"validUntil\":\"2026-06-10T15:00:00+02:00\"");
        assertFalse(rule.covers(berlin, Instant.parse("2026-06-10T11:59:59Z")));
        assertTrue(rule.covers(berlin, Instant.parse("2026-06-10T12:00:00Z")));
        assertTrue(rule.covers(berlin, Instant.parse("2026-06-10T13:00:00Z")));
        assertFalse(rule.covers(berlin, Instant.parse("2026-06-10T13:00:01Z")));
        assertThrows(tools.jackson.core.JacksonException.class, () -> rule("\"validFrom\":\"tomorrow\""));
    }

    @Test
    void theHighestPriorityDecidesAndEachCountryCountsForItself() {
        when(limiter.check(anyString(), anyInt(), any())).thenReturn(mock(LimitResult.class));
        service.add(rule("\"id\":\"low\",\"priority\":1"));
        service.add(rule("\"id\":\"high\",\"priority\":2,\"countries\":[\"DE\",\"FR\"],\"keyPattern\":\"api:*\"")
            .withId("high"));
        assertEquals(List.of("high", "low"), service.list().stream().map(CountryRule::id).toList());

        MockHttpServletRequest http = new MockHttpServletRequest();
        http.addHeader("CF-IPCountry", "FR");
        CountryRuleResponse answer = service.check(new RateLimitRequest("api:1", 2), http, null).orElseThrow();
        verify(limiter).check("geo:FR:GDPR:api:1", 2, new RateLimitConfig(5, 1));
        assertEquals("geo:FR:GDPR", answer.getAppliedRule());
        assertEquals("France", answer.getGeoInfo().detectedCountry());
    }

    @Test
    void withoutAMatchingRuleNothingIsCounted() {
        RateLimitRequest request = new RateLimitRequest("api:1", 1);
        assertTrue(service.check(request, new MockHttpServletRequest(), "8.8.8.8").isEmpty());
        service.add(rule("\"countryCode\":\"DE\""));
        assertTrue(service.check(request, new MockHttpServletRequest(), "8.8.8.8").isEmpty());
        verifyNoInteractions(limiter);
    }

    @Test
    void rulesReachOtherInstances() {
        CountryRuleService other = new CountryRuleService(store, json, limiter);
        service.add(rule("\"name\":\"no id\",\"validUntil\":\"2030-01-01T00:00:00Z\""));
        other.refresh();
        assertEquals(service.list(), other.list());
        assertTrue(other.remove(other.list().getFirst().id()));
        assertFalse(other.remove("gone"));
        service.refresh();
        assertEquals(List.of(), service.list());
    }

    @Test
    void refusesARuleWithoutUsableLimits() {
        for (String limits : new String[] {"null", "{\"capacity\":0,\"refillRate\":1}", "{\"capacity\":1,\"refillRate\":0}"}) {
            CountryRule rule = json.readValue("{\"limits\":" + limits + "}", CountryRule.class);
            assertThrows(ApiException.class, () -> service.add(rule), limits);
        }
    }
}
