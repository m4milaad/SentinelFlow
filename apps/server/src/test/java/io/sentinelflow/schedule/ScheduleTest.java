package io.sentinelflow.schedule;

import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.schedule.ScheduleRequest.LimitsConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleTest {

    private static final Instant NOON = Instant.parse("2026-06-10T12:00:00Z");

    private final InMemorySharedStore store = new InMemorySharedStore();
    private final ScheduleService service = server();

    private ScheduleService server() {
        return new ScheduleService(store, new ObjectMapper());
    }

    private static Schedule cron(String expression, Integer minutes, String zone) {
        return new ScheduleRequest(null, "*", ScheduleType.RECURRING, expression, minutes, zone, null, null,
            new LimitsConfig(5, 1, null, null), null, null, null).toSchedule("cron");
    }

    private static Schedule atNoon(String name, String pattern, int capacity, int priority) {
        return new ScheduleRequest(null, pattern, ScheduleType.ONE_TIME, null, null, null, NOON, NOON.plusSeconds(60),
            new LimitsConfig(capacity, 1, null, null), null, null, priority).toSchedule(name);
    }

    @ParameterizedTest
    @CsvSource({
        "2026-06-10T06:59:59Z, false", "2026-06-10T07:00:00Z, true",   // Wednesday, 9:00 in Berlin
        "2026-06-10T14:59:59Z, true",  "2026-06-10T15:00:00Z, false",
        "2026-06-13T10:00:00Z, false",                                 // Saturday
        "2026-12-09T07:30:00Z, false", "2026-12-09T08:00:00Z, true"    // winter time
    })
    void officeHoursLastTheWholeDayInTheirTimeZone(Instant time, boolean inForce) {
        assertEquals(inForce, cron("0 0 9 * * MON-FRI", 480, "Europe/Berlin").inForceAt(time));
    }

    @Test
    void aLongScheduleCoversMidnight() {
        Schedule night = cron("0 0 22 * * *", 480, null);
        assertTrue(night.inForceAt(Instant.parse("2026-06-11T05:59:00Z")));
        assertFalse(night.inForceAt(Instant.parse("2026-06-11T06:00:00Z")));
    }

    @Test
    void withoutADurationItLastsOneMinute() {
        Schedule schedule = cron("0 0 12 * * *", null, null);
        assertTrue(schedule.inForceAt(NOON.plusSeconds(59)));
        assertFalse(schedule.inForceAt(NOON.plusSeconds(60)));
        assertFalse(schedule.inForceAt(NOON.minusSeconds(1)));
    }

    @Test
    void aOneTimeScheduleEndsAtItsEnd() {
        Schedule sale = atNoon("sale", "*", 5, 0);
        assertFalse(sale.inForceAt(NOON.minusMillis(1)));
        assertTrue(sale.inForceAt(NOON));
        assertFalse(sale.inForceAt(NOON.plusSeconds(60)));
        assertFalse(sale.withEnabled(false).inForceAt(NOON));
    }

    @Test
    void theStrongestScheduleSetsTheLimit() {
        service.save(atNoon("all", "*", 1, 9));
        service.save(atNoon("users", "user:*", 2, 5));
        service.save(atNoon("paid", "user:paid:*", 3, 5));
        service.save(atNoon("one", "user:7", 4, 0));
        service.choose(NOON);
        assertEquals(4, service.limitsFor("user:7").getCapacity(), "an exact key wins");
        assertEquals(1, service.limitsFor("user:paid:1").getCapacity(), "then the higher priority");

        service.delete("all");
        service.choose(NOON);
        assertEquals(3, service.limitsFor("user:paid:1").getCapacity(), "then the longer pattern");
        assertEquals(2, service.limitsFor("user:1").getCapacity());
        assertNull(service.limitsFor("api:1"));
    }

    @Test
    void aChangeAppliesAtOnceHereAndAfterARefreshElsewhere() {
        ScheduleService other = server();
        service.save(new EmergencyScheduleRequest("stop", null, null, 0, 0, null).toSchedule(Instant.now()));
        assertEquals(new RateLimitConfig(0, 0), service.limitsFor("any"));
        assertNull(other.limitsFor("any"));
        other.refresh();
        assertEquals(new RateLimitConfig(0, 0), other.limitsFor("any"));

        other.setEnabled("stop", false);
        assertNull(other.limitsFor("any"));
        service.replace(new EmergencyScheduleRequest("stop", null, null, 9, 9, null).toSchedule(Instant.now()));
        assertNull(service.limitsFor("any"), "a paused schedule stays paused when it is changed");
    }

    @Test
    void readsWhatVersion21Saved() {
        store.put("schedules", "sale", """
            {"name":"sale","keyPattern":"user:*","type":"ONE_TIME","cronExpression":null,"timezone":"Asia/Kolkata",
             "startTime":"2026-06-10T12:00:00Z","endTime":"2026-06-10T13:00:00Z",
             "activeLimits":{"capacity":7,"refillRate":2,"cleanupIntervalMs":60000,"algorithm":"SLIDING_WINDOW","testMode":false},
             "fallbackLimits":null,"transition":{"rampUpMinutes":5,"rampDownMinutes":10},"priority":3,"enabled":true}""");
        service.refresh();
        service.choose(NOON);
        assertEquals(7, service.limitsFor("user:1").getCapacity());
        Schedule sale = service.find("sale").orElseThrow();
        assertEquals("Asia/Kolkata", sale.timezone().getId());
        assertEquals(new TransitionConfig(5, 10), sale.transition());
    }

    @Test
    void emergencyLimitsEndByThemselves() {
        Schedule schedule = new EmergencyScheduleRequest(null, "user:*", "PT15M", 10, 1, "attack").toSchedule(NOON);
        assertEquals("emergency-" + NOON.toEpochMilli(), schedule.name());
        assertEquals(1000, schedule.priority());
        assertTrue(schedule.inForceAt(NOON.plus(Duration.ofMinutes(14))));
        assertFalse(schedule.inForceAt(NOON.plus(Duration.ofMinutes(15))));
        for (String duration : new String[] {"15 minutes", "-PT1H", "PT0S", "PT99999999999999H"}) {
            EmergencyScheduleRequest request = new EmergencyScheduleRequest(null, null, duration, 1, 1, null);
            assertThrows(ApiException.class, () -> request.toSchedule(NOON), duration);
        }
    }
}
