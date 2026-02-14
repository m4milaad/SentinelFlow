package io.sentinelflow.ratelimit.api;

import io.sentinelflow.ratelimit.ConfigurationResolver;
import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.RateLimiterConfiguration;
import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.ratelimit.SavedLimits;
import io.sentinelflow.security.SecurityConfiguration;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for dynamic configuration management.
 */
@WebMvcTest(RateLimitConfigController.class)
@Import(RateLimitConfigControllerTest.TestConfig.class)
public class RateLimitConfigControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RateLimiterConfiguration configuration;

    @Autowired
    private ConfigurationResolver configurationResolver;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private SecurityConfiguration securityConfiguration;

    @TestConfiguration
    static class TestConfig {
        @Bean
        public RateLimiterConfiguration configuration() {
            return mock(RateLimiterConfiguration.class);
        }

        @Bean
        public ConfigurationResolver configurationResolver() {
            return mock(ConfigurationResolver.class);
        }

        @Bean
        public SavedLimits savedLimits() {
            return mock(SavedLimits.class);
        }

        @Bean
        public RateLimiterService rateLimiterService() {
            return mock(RateLimiterService.class);
        }

        @Bean
        public SecurityConfiguration securityConfiguration() {
            return mock(SecurityConfiguration.class);
        }
    }

    @BeforeEach
    void setUp() {
        // Mock SecurityConfiguration to avoid NullPointerExceptions
        SecurityConfiguration.Headers headers = new SecurityConfiguration.Headers();
        headers.setEnabled(true);
        when(securityConfiguration.getHeaders()).thenReturn(headers);
        when(securityConfiguration.getMaxRequestSize()).thenReturn("1MB");
    }

    @Test
    void test_shouldUpdateKeyConfiguration() throws Exception {
        RateLimiterConfiguration.KeyConfig keyConfig = new RateLimiterConfiguration.KeyConfig();
        keyConfig.setCapacity(25);
        keyConfig.setRefillRate(5);

        mockMvc.perform(post("/api/ratelimit/config/keys/test_key")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(keyConfig)))
                .andExpect(status().isOk())
                .andExpect(content().string("Configuration updated for key: test_key"));
    }

    @Test
    void test_shouldUpdatePatternConfiguration() throws Exception {
        RateLimiterConfiguration.KeyConfig patternConfig = new RateLimiterConfiguration.KeyConfig();
        patternConfig.setCapacity(50);
        patternConfig.setRefillRate(20);

        mockMvc.perform(post("/api/ratelimit/config/patterns/api:*")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(patternConfig)))
                .andExpect(status().isOk())
                .andExpect(content().string("Configuration updated for pattern: api:*"));
    }

    @Test
    void test_shouldUpdateDefaultConfiguration() throws Exception {
        DefaultConfigRequest request = new DefaultConfigRequest();
        request.setCapacity(15);
        request.setRefillRate(3);

        mockMvc.perform(post("/api/ratelimit/config/default")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().string("Default configuration updated"));
    }

    @Test
    void test_shouldRemoveKeyConfiguration() throws Exception {
        mockMvc.perform(delete("/api/ratelimit/config/keys/test_remove"))
                .andExpect(status().isOk())
                .andExpect(content().string("Configuration removed for key: test_remove"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"keys/test_key", "patterns/api:*"})
    void aWindowBelowOneSecondIsRefusedWithAReason(String path) throws Exception {
        mockMvc.perform(post("/api/ratelimit/config/" + path)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"capacity\":5,\"windowSeconds\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The window must be at least 1 second"));
    }

    @Test
    void theConfigurationIsReportedWithItsFields() throws Exception {
        when(configuration.describe()).thenReturn(new ConfigurationResponse(10, 2, 60_000,
                RateLimitAlgorithm.FIXED_WINDOW, Map.of("k", new RateLimiterConfiguration.KeyConfig()), Map.of(),
                true, 5));

        mockMvc.perform(get("/api/ratelimit/config"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"capacity":10,"refillRate":2,"cleanupIntervalMs":60000,"algorithm":"FIXED_WINDOW",
                         "testMode":true,"windowSeconds":5,"keyConfigs":{"k":{"capacity":0}},"patternConfigs":{}}"""));
    }

    @Test
    void test_shouldReloadConfiguration() throws Exception {
        mockMvc.perform(post("/api/ratelimit/config/reload"))
                .andExpect(status().isOk())
                .andExpect(content().string("Configuration reloaded successfully"));
    }
}