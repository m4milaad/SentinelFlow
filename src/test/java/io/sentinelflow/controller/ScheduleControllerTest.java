package io.sentinelflow.controller;

import io.sentinelflow.security.admin.AdminPrincipal;
import io.sentinelflow.security.admin.AdminRole;
import io.sentinelflow.security.admin.AdminTokenService;
import java.util.Set;
import tools.jackson.databind.ObjectMapper;
import io.sentinelflow.models.EmergencyScheduleRequest;
import io.sentinelflow.models.ScheduleRequest;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.schedule.RateLimitSchedule;
import io.sentinelflow.schedule.ScheduleManagerService;
import io.sentinelflow.schedule.ScheduleType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Tests for ScheduleController.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"ratelimiter.geographic.enabled=false"})
@AutoConfigureMockMvc
class ScheduleControllerTest {
    
    @Autowired
    private AdminTokenService tokenService;

    @Autowired
    private MockMvc mockMvc;
    
    @Autowired
    private ObjectMapper objectMapper;
    
    @Autowired
    private ScheduleManagerService scheduleManager;
    
    @BeforeEach
    void setUp() {
        // Clean up any existing schedules
        for (RateLimitSchedule schedule : scheduleManager.getAllSchedules()) {
            scheduleManager.deleteSchedule(schedule.getName());
        }
    }
    
    @Test
    void testCreateSchedule() throws Exception {
        ScheduleRequest request = createScheduleRequest();
        
        mockMvc.perform(post("/api/ratelimit/schedule").header("Authorization", operatorToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("created successfully")));
    }
    
    @Test
    void testCreateSchedule_InvalidRequest() throws Exception {
        ScheduleRequest request = createScheduleRequest();
        request.setName(null); // Invalid - no name
        
        mockMvc.perform(post("/api/ratelimit/schedule").header("Authorization", operatorToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Invalid schedule")));
    }
    
    @Test
    void testGetSchedules() throws Exception {
        // Create test schedules
        createTestScheduleInService("schedule1");
        createTestScheduleInService("schedule2");
        
        mockMvc.perform(get("/api/ratelimit/schedule").header("Authorization", operatorToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").isNotEmpty())
                .andExpect(jsonPath("$[1].name").isNotEmpty());
    }
    
    @Test
    void testGetSchedule() throws Exception {
        createTestScheduleInService("test-schedule");
        
        mockMvc.perform(get("/api/ratelimit/schedule/test-schedule").header("Authorization", operatorToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("test-schedule"))
                .andExpect(jsonPath("$.keyPattern").value("api:*"))
                .andExpect(jsonPath("$.limits.capacity").value(100))
                .andExpect(jsonPath("$.limits.refillRate").value(10));
    }
    
    @Test
    void testGetSchedule_NotFound() throws Exception {
        mockMvc.perform(get("/api/ratelimit/schedule/non-existent").header("Authorization", operatorToken()))
                .andExpect(status().isNotFound());
    }
    
    @Test
    void testUpdateSchedule() throws Exception {
        createTestScheduleInService("test-schedule");
        ScheduleRequest request = createScheduleRequest();
        request.getLimits().setCapacity(200); // Update capacity
        
        mockMvc.perform(put("/api/ratelimit/schedule/test-schedule").header("Authorization", operatorToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("updated successfully")));
    }
    
    @Test
    void testUpdateSchedule_KeepsPausedSchedulePaused() throws Exception {
        createTestScheduleInService("test-schedule");
        scheduleManager.deactivateSchedule("test-schedule");
        
        mockMvc.perform(put("/api/ratelimit/schedule/test-schedule").header("Authorization", operatorToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(createScheduleRequest())))
                .andExpect(status().isOk());
        
        assertFalse(scheduleManager.getSchedule("test-schedule").isEnabled());
    }
    
    @Test
    void testUpdateSchedule_NotFound() throws Exception {
        ScheduleRequest request = createScheduleRequest();
        
        mockMvc.perform(put("/api/ratelimit/schedule/non-existent").header("Authorization", operatorToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
    }
    
    @Test
    void testDeleteSchedule() throws Exception {
        createTestScheduleInService("test-schedule");
        
        mockMvc.perform(delete("/api/ratelimit/schedule/test-schedule").header("Authorization", operatorToken()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("deleted successfully")));
    }
    
    @Test
    void testActivateSchedule() throws Exception {
        RateLimitSchedule schedule = createTestSchedule("test-schedule");
        schedule.setEnabled(false);
        scheduleManager.createSchedule(schedule);
        
        mockMvc.perform(post("/api/ratelimit/schedule/test-schedule/activate").header("Authorization", operatorToken()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("activated successfully")));
    }
    
    @Test
    void testActivateSchedule_NotFound() throws Exception {
        mockMvc.perform(post("/api/ratelimit/schedule/non-existent/activate").header("Authorization", operatorToken()))
                .andExpect(status().isNotFound());
    }
    
    @Test
    void testDeactivateSchedule() throws Exception {
        createTestScheduleInService("test-schedule");
        
        mockMvc.perform(post("/api/ratelimit/schedule/test-schedule/deactivate").header("Authorization", operatorToken()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("deactivated successfully")));
    }
    
    @Test
    void testCreateEmergencySchedule() throws Exception {
        EmergencyScheduleRequest request = new EmergencyScheduleRequest();
        request.setName("emergency-ddos");
        request.setKeyPattern("*");
        request.setDuration("PT1H");
        request.setCapacity(100);
        request.setRefillRate(10);
        request.setReason("DDoS attack detected");
        
        mockMvc.perform(post("/api/ratelimit/schedule/emergency").header("Authorization", operatorToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("created successfully")));
    }
    
    @Test
    void testCreateEmergencySchedule_InvalidRequest() throws Exception {
        EmergencyScheduleRequest request = new EmergencyScheduleRequest();
        request.setDuration("PT1H");
        // Missing capacity and refillRate
        
        mockMvc.perform(post("/api/ratelimit/schedule/emergency").header("Authorization", operatorToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Invalid")));
    }
    
    /**
     * Helper method to create a test schedule request.
     */
    private ScheduleRequest createScheduleRequest() {
        ScheduleRequest request = new ScheduleRequest();
        request.setName("test-schedule");
        request.setKeyPattern("api:*");
        request.setType(ScheduleType.ONE_TIME);
        request.setTimezone("UTC");
        request.setStartTime(Instant.now());
        request.setEndTime(Instant.now().plus(1, ChronoUnit.HOURS));
        
        ScheduleRequest.LimitsConfig limits = new ScheduleRequest.LimitsConfig();
        limits.setCapacity(100);
        limits.setRefillRate(10);
        request.setLimits(limits);
        
        return request;
    }
    
    /**
     * Helper method to create a test schedule.
     */
    private RateLimitSchedule createTestSchedule(String name) {
        RateLimitSchedule schedule = new RateLimitSchedule(name, "api:*", ScheduleType.ONE_TIME);
        schedule.setStartTime(Instant.now());
        schedule.setEndTime(Instant.now().plus(1, ChronoUnit.HOURS));
        schedule.setActiveLimits(new RateLimitConfig(100, 10));
        return schedule;
    }
    
    /**
     * Helper method to create and persist a test schedule in the service.
     */
    private void createTestScheduleInService(String name) {
        RateLimitSchedule schedule = createTestSchedule(name);
        scheduleManager.createSchedule(schedule);
    }

    private String operatorToken() {
        return "Bearer " + tokenService.issueToken(new AdminPrincipal("ops", Set.of(AdminRole.OPERATOR), null));
    }
}
