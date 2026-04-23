package io.sentinelflow.schedule;

import com.jayway.jsonpath.JsonPath;
import io.sentinelflow.security.admin.AdminPrincipal;
import io.sentinelflow.security.admin.AdminRole;
import io.sentinelflow.security.admin.AdminTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

@SpringBootTest(properties = "ratelimiter.geographic.enabled=false")
@AutoConfigureMockMvc
class ScheduleControllerTest {

    private static final String API = "/api/ratelimit/schedule";
    private static final String SALE = """
        {"name":"sale","keyPattern":"shop:*","type":"ONE_TIME","startTime":"2020-01-01T00:00:00Z",
         "endTime":"2099-01-01T00:00:00Z","limits":{"capacity":500,"refillRate":50,"algorithm":"fixed_window"},
         "fallbackLimits":{"capacity":1,"refillRate":1},"transition":{"rampUpMinutes":5},"priority":4}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AdminTokenService tokens;
    @Autowired
    private ScheduleService schedules;

    @BeforeEach
    void startEmpty() {
        schedules.list().forEach(schedule -> schedules.delete(schedule.name()));
    }

    private String call(int status, HttpMethod method, String path, String body) throws Exception {
        String token = tokens.issueToken(new AdminPrincipal("operator", Set.of(AdminRole.OPERATOR), null));
        var response = mvc.perform(request(method, API + path).header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content(body == null ? "" : body)).andReturn().getResponse();
        assertEquals(status, response.getStatus(), response.getContentAsString());
        return response.getContentAsString();
    }

    @Test
    void addsChangesPausesAndDeletesASchedule() throws Exception {
        call(200, HttpMethod.POST, "", SALE);
        assertEquals(500, schedules.limitsFor("shop:1").getCapacity());
        String saved = call(200, HttpMethod.GET, "/sale", null);
        assertEquals("FIXED_WINDOW", JsonPath.read(saved, "$.limits.algorithm"));
        assertEquals("UTC", JsonPath.read(saved, "$.timezone"));
        assertEquals(5, (int) JsonPath.read(saved, "$.transition.rampUpMinutes"));
        assertEquals(true, JsonPath.read(saved, "$.active"));

        call(200, HttpMethod.POST, "/sale/deactivate", null);
        call(200, HttpMethod.PUT, "/sale", SALE.replace("500", "600").replace("\"sale\"", "\"other\""));
        assertNull(schedules.limitsFor("shop:1"));
        call(200, HttpMethod.POST, "/sale/activate", null);
        assertEquals(600, schedules.limitsFor("shop:1").getCapacity());
        assertEquals(1, (int) JsonPath.read(call(200, HttpMethod.GET, "", null), "$.length()"));

        call(200, HttpMethod.DELETE, "/sale", null);
        call(404, HttpMethod.GET, "/sale", null);
        call(404, HttpMethod.PUT, "/sale", SALE);
        call(404, HttpMethod.POST, "/sale/activate", null);
        call(404, HttpMethod.POST, "/sale/deactivate", null);
    }

    @Test
    void setsAnEmergencyLimit() throws Exception {
        call(200, HttpMethod.POST, "", SALE);
        call(200, HttpMethod.POST, "/emergency", "{\"capacity\":3,\"refillRate\":1,\"duration\":\"PT5M\"}");
        assertEquals(3, schedules.limitsFor("shop:1").getCapacity());
        call(400, HttpMethod.POST, "/emergency", "{\"duration\":\"PT5M\"}");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        "name":"sale",                      |                                      | needs a name
        "keyPattern":"shop:*"               | "keyPattern":" "                     | key or a pattern
        "type":"ONE_TIME",                  |                                      | needs a type
        "type":"ONE_TIME"                   | "type":"RECURRING"                   | needs a cron expression
        "type":"ONE_TIME"                   | "type":"RECURRING","cronExpression":"at nine" | 6 valid fields
        "type":"ONE_TIME"                   | "type":"RECURRING","durationMinutes":0 | at least 1 minute
        "startTime":"2020-01-01T00:00:00Z", |                                      | a later end
        2099-01-01                          | 2019-01-01                           | a later end
        "capacity":500                      | "capacity":-1                        | 0 or more
        "refillRate":50,                    |                                      | 0 or more
        fixed_window                        | magic                                | algorithm does not exist
        "priority":4                        | "timezone":"Mars/Base"               | time zone does not exist
        """)
    void saysWhatIsWrong(String part, String replacement, String reason) throws Exception {
        String body = SALE.replace(part, replacement == null ? "" : replacement);
        String error = JsonPath.read(call(400, HttpMethod.POST, "", body), "$.error");
        assertEquals(true, error.contains(reason), error);
        assertEquals(0, schedules.list().size());
    }
}
