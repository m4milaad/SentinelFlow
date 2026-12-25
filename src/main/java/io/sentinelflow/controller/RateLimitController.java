package io.sentinelflow.controller;

import io.sentinelflow.adaptive.AdaptiveRateLimitEngine;
import io.sentinelflow.adaptive.AnomalyDetector;
import io.sentinelflow.history.AccessLog;
import io.sentinelflow.history.TrafficHistory;
import io.sentinelflow.loadtest.LoadTestService;
import io.sentinelflow.loadtest.LoadTestSettings;
import io.sentinelflow.models.AdaptiveInfo;
import io.sentinelflow.models.RateLimitRequest;
import io.sentinelflow.models.RateLimitResponse;
import io.sentinelflow.models.CompositeRateLimitResponse;
import io.sentinelflow.models.GeographicRateLimitResponse;
import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.ratelimit.CompositeRateLimiterService;
import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.geo.GeographicRateLimitService;
import io.sentinelflow.security.ApiKeyService;
import io.sentinelflow.security.IpAddressExtractor;
import io.sentinelflow.security.IpSecurityService;
import io.sentinelflow.security.abuse.AbuseMitigationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/ratelimit")
@Tag(name = "Rate Limit", description = "Rate limiting operations for token bucket algorithm")
public class RateLimitController {
    private static final Logger logger = LoggerFactory.getLogger(RateLimitController.class);

    private final RateLimiterService rateLimiterService;
    private final CompositeRateLimiterService compositeRateLimiterService;
    private final GeographicRateLimitService geographicRateLimitService;
    private final ApiKeyService apiKeyService;
    private final IpSecurityService ipSecurityService;
    private final IpAddressExtractor ipAddressExtractor;
    private final AdaptiveRateLimitEngine adaptiveEngine;
    private final AnomalyDetector anomalyDetector;
    private final AbuseMitigationService abuseMitigationService;
    private final LoadTestService loadTestService;
    private final TrafficHistory trafficHistory;
    private final AccessLog accessLog;
    
    @Value("${ratelimiter.geographic.enabled:false}")
    private boolean geographicRateLimitingEnabled;
    
    @Value("${ratelimiter.adaptive.enabled:false}")
    private boolean adaptiveRateLimitingEnabled;

    public RateLimitController(RateLimiterService rateLimiterService,
                              CompositeRateLimiterService compositeRateLimiterService,
                              @org.springframework.beans.factory.annotation.Autowired(required = false) GeographicRateLimitService geographicRateLimitService,
                              ApiKeyService apiKeyService,
                              IpSecurityService ipSecurityService,
                              IpAddressExtractor ipAddressExtractor,
                              AdaptiveRateLimitEngine adaptiveEngine,
                              AnomalyDetector anomalyDetector,
                              AbuseMitigationService abuseMitigationService,
                              LoadTestService loadTestService,
                              TrafficHistory trafficHistory,
                              AccessLog accessLog) {
        this.rateLimiterService = rateLimiterService;
        this.compositeRateLimiterService = compositeRateLimiterService;
        this.geographicRateLimitService = geographicRateLimitService;
        this.apiKeyService = apiKeyService;
        this.ipSecurityService = ipSecurityService;
        this.ipAddressExtractor = ipAddressExtractor;
        this.adaptiveEngine = adaptiveEngine;
        this.anomalyDetector = anomalyDetector;
        this.abuseMitigationService = abuseMitigationService;
        this.loadTestService = loadTestService;
        this.trafficHistory = trafficHistory;
        this.accessLog = accessLog;
    }

    @PostMapping("/check")
    @Operation(summary = "Check rate limit for a key",
               description = "Checks if a request is allowed based on the configured rate limits for the given key. Supports geographic rate limiting when enabled.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", 
                    description = "Request allowed",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = RateLimitResponse.class),
                                     examples = @ExampleObject(value = "{\"key\":\"user:123\",\"tokensRequested\":1,\"allowed\":true}"))),
        @ApiResponse(responseCode = "429", 
                    description = "Rate limit exceeded",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = RateLimitResponse.class),
                                     examples = @ExampleObject(value = "{\"key\":\"user:123\",\"tokensRequested\":1,\"allowed\":false}"))),
        @ApiResponse(responseCode = "401", 
                    description = "Invalid API key",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = RateLimitResponse.class))),
        @ApiResponse(responseCode = "403", 
                    description = "IP address not allowed",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = RateLimitResponse.class)))
    })
    public ResponseEntity<RateLimitResponse> checkRateLimit(
            @Parameter(description = "Rate limit request containing key, tokens, optional API key, and optional client info for geographic rate limiting",
                      required = true,
                      content = @Content(examples = @ExampleObject(value = "{\"key\":\"user:123\",\"tokens\":1,\"apiKey\":\"your-api-key\",\"clientInfo\":{\"sourceIP\":\"192.168.1.1\",\"countryCode\":\"US\"}}")))
            @Valid @RequestBody RateLimitRequest request,
            HttpServletRequest httpRequest) {

        LoadTestSettings loadTest = loadTestService.settingsFor(
            httpRequest.getHeader(LoadTestService.HEADER), request.getKey());
        if (loadTest != null) {
            return checkForLoadTest(request, loadTest);
        }

        long start = System.nanoTime();
        String clientIp = ipAddressExtractor.getClientIpAddress(httpRequest);
        ResponseEntity<RateLimitResponse> response = decide(request, httpRequest, clientIp);
        long duration = System.nanoTime() - start;

        int status = response.getStatusCode().value();
        String apiKeyId = apiKeyService.idOf(request.getApiKey());
        accessLog.record(new AccessLog.Entry(Instant.now(), request.getKey(), apiKeyId, clientIp, status,
            request.getTokens(), duration / 1e6));
        if (status == HttpStatus.OK.value() || status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            trafficHistory.record(request.getKey(), algorithmOf(request, response.getBody()), apiKeyId,
                status == HttpStatus.OK.value(), duration);
        }
        return response;
    }

    /** Same limiter as for callers, without what is about the caller: address, API key, blocks. */
    private ResponseEntity<RateLimitResponse> checkForLoadTest(RateLimitRequest request, LoadTestSettings loadTest) {
        String key = request.getKey();
        RateLimitConfig config = rateLimiterService.getKeyConfiguration(key);
        if (loadTest.algorithm() != null) {
            config = new RateLimitConfig(config.getCapacity(), config.getRefillRate(), config.getCleanupIntervalMs(),
                loadTest.algorithm());
        }
        boolean allowed = rateLimiterService.isAllowed(key, request.getTokens(), config);
        return ResponseEntity.status(allowed ? HttpStatus.OK : HttpStatus.TOO_MANY_REQUESTS)
            .body(new RateLimitResponse(key, request.getTokens(), allowed));
    }

    private String algorithmOf(RateLimitRequest request, RateLimitResponse response) {
        RateLimitConfig config;
        if (response instanceof CompositeRateLimitResponse) {
            return RateLimitAlgorithm.COMPOSITE.name();
        } else if (response instanceof GeographicRateLimitResponse geographic) {
            config = geographic.getAppliedLimits();
        } else {
            config = rateLimiterService.getKeyConfiguration(request.getKey());
        }
        return config != null ? config.getAlgorithm().name() : "UNKNOWN";
    }

    private ResponseEntity<RateLimitResponse> decide(RateLimitRequest request, HttpServletRequest httpRequest,
                                                     String clientIp) {
        // Check IP whitelist/blacklist
        if (!ipSecurityService.isIpAllowed(clientIp)) {
            RateLimitResponse response = new RateLimitResponse(request.getKey(), request.getTokens(), false);
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
        }
        
        // Validate API key if provided or required
        if (!apiKeyService.isValidApiKey(request.getApiKey())) {
            RateLimitResponse response = new RateLimitResponse(request.getKey(), request.getTokens(), false);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        }
        
        String key = request.getKey();

        if (abuseMitigationService.isBlocked(key)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "60")
                .body(new RateLimitResponse(key, request.getTokens(), false));
        }
        if (adaptiveRateLimitingEnabled || abuseMitigationService.isEnabled()) {
            anomalyDetector.recordRequest(key, request.getTokens());
        }

        // A geographic rule replaces the standard limits for the key
        if (geographicRateLimitingEnabled && geographicRateLimitService != null) {
            Map<String, String> headers = extractGeographicHeaders(httpRequest);
            try {
                if (geographicRateLimitService.hasApplicableRule(request, clientIp, headers)) {
                    GeographicRateLimitResponse geoResponse = geographicRateLimitService.checkGeographicRateLimit(
                        request, clientIp, headers
                    );
                    if (adaptiveRateLimitingEnabled) {
                        adaptiveEngine.recordTrafficEvent(key, request.getTokens(), geoResponse.isAllowed());
                    }
                    return ResponseEntity
                        .status(geoResponse.isAllowed() ? HttpStatus.OK : HttpStatus.TOO_MANY_REQUESTS)
                        .body(geoResponse);
                }
            } catch (Exception e) {
                // Log error but continue with standard rate limiting
                logger.warn("Geographic rate limiting failed for key: {}, falling back to standard rate limiting", 
                          key, e);
            }
        }
        
        // Check if this is a composite rate limiting request
        if (request.getAlgorithm() == RateLimitAlgorithm.COMPOSITE || request.getCompositeConfig() != null) {
            // Handle composite rate limiting
            CompositeRateLimitResponse compositeResponse = compositeRateLimiterService.checkCompositeRateLimit(
                key, request.getTokens(), request.getCompositeConfig()
            );
            
            // Record traffic event for adaptive learning
            if (adaptiveRateLimitingEnabled) {
                adaptiveEngine.recordTrafficEvent(key, request.getTokens(), compositeResponse.isAllowed());
            }
            
            if (compositeResponse.isAllowed()) {
                return ResponseEntity.ok(compositeResponse);
            } else {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(compositeResponse);
            }
        } else {
            // Standard single-algorithm rate limiting
            boolean allowed = rateLimiterService.isAllowed(key, request.getTokens());
            
            // Record traffic event for adaptive learning
            if (adaptiveRateLimitingEnabled) {
                adaptiveEngine.recordTrafficEvent(key, request.getTokens(), allowed);
            }
            
            // Build adaptive info if enabled
            AdaptiveInfo adaptiveInfo = null;
            if (adaptiveRateLimitingEnabled) {
                adaptiveInfo = buildAdaptiveInfo(key);
            }
            
            RateLimitResponse response = new RateLimitResponse(key, request.getTokens(), allowed, adaptiveInfo);
            
            if (allowed) {
                return ResponseEntity.ok(response);
            } else {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(response);
            }
        }
    }
    
    /**
     * Extract geographic headers from HTTP request for location detection.
     */
    private Map<String, String> extractGeographicHeaders(HttpServletRequest request) {
        Map<String, String> headers = new HashMap<>();
        
        // CloudFlare headers
        addHeaderIfPresent(headers, request, "CF-IPCountry");
        addHeaderIfPresent(headers, request, "CF-IPContinent");
        addHeaderIfPresent(headers, request, "CF-IPCity");
        addHeaderIfPresent(headers, request, "CF-Timezone");
        
        // AWS CloudFront headers
        addHeaderIfPresent(headers, request, "CloudFront-Viewer-Country");
        addHeaderIfPresent(headers, request, "CloudFront-Viewer-Country-Region");
        
        // Azure CDN headers
        addHeaderIfPresent(headers, request, "X-MS-Country-Code");
        addHeaderIfPresent(headers, request, "X-Country-Code");
        
        // Generic geographic headers
        addHeaderIfPresent(headers, request, "X-Country");
        addHeaderIfPresent(headers, request, "X-Region");
        addHeaderIfPresent(headers, request, "X-City");
        addHeaderIfPresent(headers, request, "X-Timezone");
        addHeaderIfPresent(headers, request, "X-GeoIP-Country");
        
        return headers;
    }
    
    /**
     * Build adaptive info for the response if adaptive rate limiting is enabled
     */
    private AdaptiveInfo buildAdaptiveInfo(String key) {
        try {
            AdaptiveRateLimitEngine.AdaptedLimits adaptedLimits = adaptiveEngine.getAdaptedLimits(key);
            
            if (adaptedLimits != null) {
                AdaptiveInfo.OriginalLimits originalLimits = new AdaptiveInfo.OriginalLimits(
                    adaptedLimits.originalCapacity,
                    adaptedLimits.originalRefillRate
                );
                
                AdaptiveInfo.CurrentLimits currentLimits = new AdaptiveInfo.CurrentLimits(
                    adaptedLimits.adaptedCapacity,
                    adaptedLimits.adaptedRefillRate
                );
                
                String reasoning = adaptedLimits.reasoning.getOrDefault("decision", "Adaptive adjustment applied");
                String nextEvaluation = "PT5M"; // 5 minutes default
                
                return new AdaptiveInfo(
                    originalLimits,
                    currentLimits,
                    reasoning,
                    adaptedLimits.timestamp,
                    nextEvaluation
                );
            }
        } catch (Exception e) {
            logger.debug("Could not build adaptive info for key: {}", key, e);
        }
        return null;
    }
    
    /**
     * Add header to map if present in request.
     */
    private void addHeaderIfPresent(Map<String, String> headers, HttpServletRequest request, String headerName) {
        String headerValue = request.getHeader(headerName);
        if (headerValue != null && !headerValue.trim().isEmpty()) {
            headers.put(headerName, headerValue.trim());
        }
    }
}
