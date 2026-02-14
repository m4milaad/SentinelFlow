package io.sentinelflow.ratelimit.api;

import tools.jackson.databind.ObjectMapper;
import io.sentinelflow.ratelimit.CombinationLogic;
import io.sentinelflow.ratelimit.CompositeRateLimitConfig;
import io.sentinelflow.ratelimit.LimitResult;
import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.security.ApiKeyService;
import io.sentinelflow.security.IpAddressExtractor;
import io.sentinelflow.security.IpSecurityService;
import io.sentinelflow.security.SecurityConfiguration;
import org.junit.jupiter.api.Test;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.BeforeEach;

@WebMvcTest(controllers = RateLimitController.class)
@Import(RateLimitControllerTest.TestConfig.class)
public class RateLimitControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private io.sentinelflow.ratelimit.CompositeRateLimiterService compositeRateLimiterService;

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private IpSecurityService ipSecurityService;

    @Autowired
    private IpAddressExtractor ipAddressExtractor;

    @Autowired
    private SecurityConfiguration securityConfiguration;

    @TestConfiguration
    static class TestConfig {
        @Bean
        public RateLimiterService rateLimiterService() {
            return mock(RateLimiterService.class);
        }

        @Bean
        public io.sentinelflow.ratelimit.CompositeRateLimiterService compositeRateLimiterService() {
            return mock(io.sentinelflow.ratelimit.CompositeRateLimiterService.class);
        }

        @Bean
        public ApiKeyService apiKeyService() {
            return mock(ApiKeyService.class);
        }

        @Bean
        public IpSecurityService ipSecurityService() {
            return mock(IpSecurityService.class);
        }

        @Bean
        public IpAddressExtractor ipAddressExtractor() {
            return mock(IpAddressExtractor.class);
        }

        @Bean
        public SecurityConfiguration securityConfiguration() {
            return mock(SecurityConfiguration.class);
        }
        
        @Bean
        public io.sentinelflow.geo.CountryRuleService countryRules() {
            return mock(io.sentinelflow.geo.CountryRuleService.class);
        }
        
        @Bean
        public io.sentinelflow.adaptive.TrafficWatch trafficWatch() {
            return mock(io.sentinelflow.adaptive.TrafficWatch.class);
        }

        @Bean
        public io.sentinelflow.security.abuse.AbuseMitigationService abuseMitigationService() {
            return mock(io.sentinelflow.security.abuse.AbuseMitigationService.class);
        }

        @Bean
        public io.sentinelflow.loadtest.LoadTestService loadTestService() {
            return mock(io.sentinelflow.loadtest.LoadTestService.class);
        }

        @Bean
        public io.sentinelflow.history.TrafficHistory trafficHistory() {
            return mock(io.sentinelflow.history.TrafficHistory.class);
        }

        @Bean
        public io.sentinelflow.history.AccessLog accessLog() {
            return mock(io.sentinelflow.history.AccessLog.class);
        }

        @Bean
        public io.sentinelflow.adaptive.AdaptiveLimits adaptiveLimits() {
            return mock(io.sentinelflow.adaptive.AdaptiveLimits.class);
        }
    }

    @BeforeEach
    public void setUp() {
        // Mock SecurityConfiguration to avoid NullPointerExceptions
        SecurityConfiguration.Headers headers = new SecurityConfiguration.Headers();
        headers.setEnabled(true);
        when(securityConfiguration.getHeaders()).thenReturn(headers);
        when(securityConfiguration.getMaxRequestSize()).thenReturn("1MB");
    }

    @Test
    public void testSuccessfulRateLimitCheck() throws Exception {
        // Mock all security services to allow the request
        when(ipAddressExtractor.getClientIpAddress(any())).thenReturn("127.0.0.1");
        when(ipSecurityService.isIpAllowed("127.0.0.1")).thenReturn(true);
        when(apiKeyService.isValidApiKey(null)).thenReturn(true);
        when(rateLimiterService.check("user1", 5)).thenReturn(new LimitResult(true, 10, 9, 0, 500));
        
        RateLimitRequest request = new RateLimitRequest("user1", 5);
        
        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.key").value("user1"))
                .andExpect(jsonPath("$.tokensRequested").value(5))
                .andExpect(jsonPath("$.allowed").value(true));
    }

    @Test
    public void testSuccessfulRateLimitCheckWithApiKey() throws Exception {
        // Mock all security services to allow the request with API key
        when(ipAddressExtractor.getClientIpAddress(any())).thenReturn("127.0.0.1");
        when(ipSecurityService.isIpAllowed("127.0.0.1")).thenReturn(true);
        when(apiKeyService.isValidApiKey("valid-api-key")).thenReturn(true);
        when(rateLimiterService.check("user1", 5)).thenReturn(new LimitResult(true, 10, 9, 0, 500));
        
        RateLimitRequest request = new RateLimitRequest("user1", 5, "valid-api-key");
        
        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.key").value("user1"))
                .andExpect(jsonPath("$.tokensRequested").value(5))
                .andExpect(jsonPath("$.allowed").value(true));
    }

    @Test
    public void testInvalidApiKey() throws Exception {
        when(ipAddressExtractor.getClientIpAddress(any())).thenReturn("127.0.0.1");
        when(ipSecurityService.isIpAllowed("127.0.0.1")).thenReturn(true);
        when(apiKeyService.isValidApiKey("invalid-api-key")).thenReturn(false);
        
        RateLimitRequest request = new RateLimitRequest("user1", 5, "invalid-api-key");
        
        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.key").value("user1"))
                .andExpect(jsonPath("$.tokensRequested").value(5))
                .andExpect(jsonPath("$.allowed").value(false));
    }

    @Test
    public void testIpAddressBlocked() throws Exception {
        when(ipAddressExtractor.getClientIpAddress(any())).thenReturn("192.168.1.100");
        when(ipSecurityService.isIpAllowed("192.168.1.100")).thenReturn(false);
        
        RateLimitRequest request = new RateLimitRequest("user1", 5);
        
        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.key").value("user1"))
                .andExpect(jsonPath("$.tokensRequested").value(5))
                .andExpect(jsonPath("$.allowed").value(false));
    }

    @Test
    public void testRateLimitExceeded() throws Exception {
        when(ipAddressExtractor.getClientIpAddress(any())).thenReturn("127.0.0.1");
        when(ipSecurityService.isIpAllowed("127.0.0.1")).thenReturn(true);
        when(apiKeyService.isValidApiKey(null)).thenReturn(true);
        when(rateLimiterService.check("user2", 1)).thenReturn(new LimitResult(false, 10, 0, 500, 5000));
        
        RateLimitRequest request = new RateLimitRequest("user2", 1);
        
        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.key").value("user2"))
                .andExpect(jsonPath("$.tokensRequested").value(1))
                .andExpect(jsonPath("$.allowed").value(false));
    }

    @Test
    public void testInvalidRequestBlankKey() throws Exception {
        RateLimitRequest request = new RateLimitRequest("", 5);
        
        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void testInvalidRequestZeroTokens() throws Exception {
        RateLimitRequest request = new RateLimitRequest("user4", 0);
        
        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void testDefaultTokensValue() throws Exception {
        when(ipAddressExtractor.getClientIpAddress(any())).thenReturn("127.0.0.1");
        when(ipSecurityService.isIpAllowed("127.0.0.1")).thenReturn(true);
        when(apiKeyService.isValidApiKey(null)).thenReturn(true);
        when(rateLimiterService.check("user7", 1)).thenReturn(new LimitResult(true, 10, 9, 0, 500));
        
        // Test that tokens defaults to 1 when not specified
        String requestJson = "{\"key\":\"user7\"}";
        
        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("user7"))
                .andExpect(jsonPath("$.tokensRequested").value(1))
                .andExpect(jsonPath("$.allowed").value(true));
    }

    @Test
    public void compositeConfigJsonIsReadAndWrittenWithTheSameFields() throws Exception {
        String full = """
            {"limits":[{"name":"a","algorithm":"FIXED_WINDOW","scope":"USER","capacity":5,"refillRate":2,\
            "weight":2.5,"priority":3,"keyPattern":"user:*","key":"org:acme","windowSeconds":30}],\
            "combinationLogic":"WEIGHTED_AVERAGE","weights":{"a":4.0},"hierarchical":true}""";
        String minimal = """
            {"limits":[{"name":"a","capacity":5,"refillRate":2}]}""";

        assertEquals("""
            {"limits":[{"name":"a","algorithm":"FIXED_WINDOW","scope":"USER","capacity":5,"refillRate":2,"weight":2.5,"priority":3,"keyPattern":"user:*","key":"org:acme","windowSeconds":30}],"combinationLogic":"WEIGHTED_AVERAGE","weights":{"a":4.0},"hierarchical":true}""", objectMapper.writeValueAsString(objectMapper.readValue(full, CompositeRateLimitConfig.class)));
        assertEquals("""
            {"limits":[{"name":"a","algorithm":"TOKEN_BUCKET","scope":null,"capacity":5,"refillRate":2,"weight":1.0,"priority":0,"keyPattern":null,"key":null,"windowSeconds":null}],"combinationLogic":"ALL_MUST_PASS","weights":null,"hierarchical":false}""", objectMapper.writeValueAsString(objectMapper.readValue(minimal, CompositeRateLimitConfig.class)));
    }

    @Test
    public void compositeResponseJsonKeepsItsFieldsAndTheirOrder() throws Exception {
        when(ipAddressExtractor.getClientIpAddress(any())).thenReturn("127.0.0.1");
        when(ipSecurityService.isIpAllowed("127.0.0.1")).thenReturn(true);
        when(apiKeyService.isValidApiKey(null)).thenReturn(true);
        when(compositeRateLimiterService.checkCompositeRateLimit(eq("json"), eq(1), any())).thenReturn(
            new CompositeRateLimitResponse("json", 1, new LimitResult(false, 5, 0, 500, 5000),
                Map.of("a", new CompositeRateLimitResponse.ComponentResult(false, 0, 5, null)), "a",
                new CompositeRateLimitResponse.CombinationResult(CombinationLogic.ALL_MUST_PASS, 0.0, Map.of("a", 0.0))));

        mockMvc.perform(post("/api/ratelimit/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"json\",\"compositeConfig\":{\"limits\":[]}}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().string("""
            {"adaptiveInfo":null,"allowed":false,"combinationResult":{"logic":"ALL_MUST_PASS","overallScore":0.0,"componentScores":{"a":0.0}},"componentResults":{"a":{"allowed":false,"currentTokens":0,"capacity":5,"scope":null}},"key":"json","limit":5,"limitingComponent":"a","remaining":0,"resetAfterMs":5000,"retryAfterMs":500,"tokensRequested":1}"""));
    }
}
