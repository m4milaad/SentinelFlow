package io.sentinelflow.ratelimit.api;

import io.sentinelflow.adaptive.AdaptiveLimits;
import io.sentinelflow.adaptive.TrafficWatch;
import io.sentinelflow.geo.CountryRuleResponse;
import io.sentinelflow.geo.CountryRuleService;
import io.sentinelflow.history.AccessLog;
import io.sentinelflow.history.TrafficHistory;
import io.sentinelflow.loadtest.LoadTestService;
import io.sentinelflow.loadtest.LoadTestSettings;
import io.sentinelflow.ratelimit.CompositeRateLimitConfig;
import io.sentinelflow.ratelimit.CompositeRateLimiterService;
import io.sentinelflow.ratelimit.LimitResult;
import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.RateLimitConfig;
import io.sentinelflow.ratelimit.RateLimiterService;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Optional;

@RestController
@RequestMapping("/api/ratelimit")
@Tag(name = "Rate Limit", description = "Rate limiting operations for token bucket algorithm")
public class RateLimitController {

    private final RateLimiterService rateLimiterService;
    private final CompositeRateLimiterService compositeRateLimiterService;
    private final CountryRuleService countryRules; // null if turned off
    private final ApiKeyService apiKeyService;
    private final IpSecurityService ipSecurityService;
    private final IpAddressExtractor ipAddressExtractor;
    private final AdaptiveLimits adaptiveLimits;
    private final TrafficWatch trafficWatch;
    private final AbuseMitigationService abuseMitigationService;
    private final LoadTestService loadTestService;
    private final TrafficHistory trafficHistory;
    private final AccessLog accessLog;
    
    public RateLimitController(RateLimiterService rateLimiterService,
                              CompositeRateLimiterService compositeRateLimiterService,
                              @org.springframework.beans.factory.annotation.Autowired(required = false) CountryRuleService countryRules,
                              ApiKeyService apiKeyService,
                              IpSecurityService ipSecurityService,
                              IpAddressExtractor ipAddressExtractor,
                              AdaptiveLimits adaptiveLimits,
                              TrafficWatch trafficWatch,
                              AbuseMitigationService abuseMitigationService,
                              LoadTestService loadTestService,
                              TrafficHistory trafficHistory,
                              AccessLog accessLog) {
        this.rateLimiterService = rateLimiterService;
        this.compositeRateLimiterService = compositeRateLimiterService;
        this.countryRules = countryRules;
        this.apiKeyService = apiKeyService;
        this.ipSecurityService = ipSecurityService;
        this.ipAddressExtractor = ipAddressExtractor;
        this.adaptiveLimits = adaptiveLimits;
        this.trafficWatch = trafficWatch;
        this.abuseMitigationService = abuseMitigationService;
        this.loadTestService = loadTestService;
        this.trafficHistory = trafficHistory;
        this.accessLog = accessLog;
    }

    @PostMapping("/check")
    @Operation(summary = "Check rate limit for a key",
               description = "Checks if a request is allowed based on the configured rate limits for the given key. Supports geographic rate limiting when enabled.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", 
                    description = "Request allowed",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = RateLimitResponse.class),
                                     examples = @ExampleObject("{\"key\":\"user:123\",\"tokensRequested\":1,\"allowed\":true,\"limit\":10,\"remaining\":9,\"resetAfterMs\":500}"))),
        @ApiResponse(responseCode = "429", 
                    description = "Rate limit exceeded",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = RateLimitResponse.class),
                                     examples = @ExampleObject("{\"key\":\"user:123\",\"tokensRequested\":1,\"allowed\":false,\"limit\":10,\"remaining\":0,\"retryAfterMs\":320,\"resetAfterMs\":4820}"))),
        @ApiResponse(responseCode = "401", 
                    description = "Invalid API key",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = RateLimitResponse.class))),
        @ApiResponse(responseCode = "403", 
                    description = "IP address not allowed, or the API key may not be used for this rate limit key",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = RateLimitResponse.class)))
    })
    public ResponseEntity<RateLimitResponse> checkRateLimit(
            @Parameter(description = "Rate limit request containing key, tokens, optional API key, and optional client info for geographic rate limiting",
                      required = true,
                      content = @Content(examples = @ExampleObject("{\"key\":\"user:123\",\"tokens\":1,\"apiKey\":\"your-api-key\",\"clientInfo\":{\"sourceIP\":\"192.168.1.1\",\"countryCode\":\"US\"}}")))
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

    /**
     * The same check for API gateways, which send headers and read the status, and cannot build a JSON body.
     * Any method, because Envoy repeats the one of the caller.
     */
    @RequestMapping("/gateway")
    @Operation(summary = "Check rate limit for a gateway",
               description = "For NGINX (auth_request) and Envoy (ext_authz). Answers with an empty body and the rate limit headers.")
    public ResponseEntity<Void> checkForGateway(
            @Parameter(description = "The rate limit key. The gateway must set it itself, not pass on what a caller sent")
            @RequestHeader("X-RateLimit-Key") @NotBlank @Size(max = 512) String key,
            @RequestHeader(name = "X-RateLimit-Tokens", defaultValue = "1") @Min(1) int tokens,
            @RequestHeader(name = "X-Api-Key", required = false) String apiKey,
            @Parameter(description = "The status for a used up limit. NGINX needs 403, as it turns 429 into 500")
            @RequestParam(name = "limited", defaultValue = "429") @Min(400) @Max(499) int limitedStatus,
            HttpServletRequest httpRequest) {
        ResponseEntity<RateLimitResponse> checked =
            checkRateLimit(new RateLimitRequest(key, tokens, apiKey), httpRequest);
        boolean limited = checked.getStatusCode().isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS);
        return ResponseEntity.status(limited ? limitedStatus : checked.getStatusCode().value())
            .headers(checked.getHeaders())
            .header("X-RateLimit-Exceeded", String.valueOf(limited))
            .build();
    }

    /** Every key that is counted must be within the API key's scope, also those named inside a composite check. */
    private boolean isOutOfScope(RateLimitRequest request) {
        String apiKey = request.getApiKey();
        if (apiKeyService.isOutOfScope(apiKey, request.getKey())) {
            return true;
        }
        CompositeRateLimitConfig composite = request.getCompositeConfig();
        return composite != null && composite.getLimits() != null && composite.getLimits().stream()
            .anyMatch(limit -> limit != null && limit.getKey() != null
                && apiKeyService.isOutOfScope(apiKey, limit.getKey()));
    }

    /** Same limiter as for callers, without what is about the caller: address, API key, blocks. */
    private ResponseEntity<RateLimitResponse> checkForLoadTest(RateLimitRequest request, LoadTestSettings loadTest) {
        String key = request.getKey();
        RateLimitConfig config = rateLimiterService.getKeyConfiguration(key);
        if (loadTest.algorithm() != null) {
            config = config.withAlgorithm(loadTest.algorithm());
        }
        return answer(new RateLimitResponse(key, request.getTokens(),
            rateLimiterService.check(key, request.getTokens(), config)));
    }

    /** 200 or 429, with the usual rate limit headers. Times are in seconds from now, rounded up. */
    private static ResponseEntity<RateLimitResponse> answer(RateLimitResponse response) {
        ResponseEntity.BodyBuilder answer = ResponseEntity.status(
            response.isAllowed() ? HttpStatus.OK : HttpStatus.TOO_MANY_REQUESTS);
        if (response.getLimit() != null) {
            answer.header("X-RateLimit-Limit", String.valueOf(response.getLimit()));
            answer.header("X-RateLimit-Remaining", String.valueOf(response.getRemaining()));
        }
        if (response.getResetAfterMs() != null) {
            answer.header("X-RateLimit-Reset", seconds(response.getResetAfterMs()));
        }
        if (response.getRetryAfterMs() != null) {
            answer.header(HttpHeaders.RETRY_AFTER, seconds(response.getRetryAfterMs()));
        }
        return answer.body(response);
    }

    private static String seconds(long milliseconds) {
        return String.valueOf(Math.ceilDiv(milliseconds, 1000L));
    }

    private String algorithmOf(RateLimitRequest request, RateLimitResponse response) {
        RateLimitConfig config;
        if (response instanceof CompositeRateLimitResponse) {
            return RateLimitAlgorithm.COMPOSITE.name();
        } else if (response instanceof CountryRuleResponse geographic) {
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
        
        if (isOutOfScope(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new RateLimitResponse(request.getKey(), request.getTokens(), false));
        }

        String key = request.getKey();

        if (abuseMitigationService.isBlocked(key)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "60")
                .body(new RateLimitResponse(key, request.getTokens(), false));
        }
        if (adaptiveLimits.isEnabled() || abuseMitigationService.isEnabled()) {
            trafficWatch.record(key, request.getTokens());
        }

        // A country rule replaces the normal limits for the key
        if (countryRules != null) {
            Optional<CountryRuleResponse> decided = countryRules.check(request, httpRequest, clientIp);
            if (decided.isPresent()) {
                return answer(decided.get());
            }
        }
        
        // Check if this is a composite rate limiting request
        if (request.getAlgorithm() == RateLimitAlgorithm.COMPOSITE || request.getCompositeConfig() != null) {
            // Handle composite rate limiting
            CompositeRateLimitResponse compositeResponse = compositeRateLimiterService.checkCompositeRateLimit(
                key, request.getTokens(), request.getCompositeConfig()
            );
            
            return answer(compositeResponse);
        } else {
            // Standard single-algorithm rate limiting
            LimitResult result = rateLimiterService.check(key, request.getTokens());
            return answer(new RateLimitResponse(key, request.getTokens(), result, adaptiveLimits.infoFor(key)));
        }
    }
}
