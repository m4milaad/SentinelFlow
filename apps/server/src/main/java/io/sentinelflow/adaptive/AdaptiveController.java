package io.sentinelflow.adaptive;

import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.security.ApiKeyService;
import io.sentinelflow.security.IpAddressExtractor;
import io.sentinelflow.security.IpSecurityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/ratelimit/adaptive")
@Tag(name = "Adaptive Rate Limiting", description = "Limits that follow the traffic and the load of your services")
public class AdaptiveController {

    private final AdaptiveLimits limits;
    private final ApiKeyService apiKeys;
    private final IpSecurityService addressRules;
    private final IpAddressExtractor addresses;

    public AdaptiveController(AdaptiveLimits limits, ApiKeyService apiKeys, IpSecurityService addressRules,
                              IpAddressExtractor addresses) {
        this.limits = limits;
        this.apiKeys = apiKeys;
        this.addressRules = addressRules;
        this.addresses = addresses;
    }

    @PostMapping("/health")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
        summary = "Report the health of a protected service",
        description = "Send it about every 15 seconds, with an API key (X-Api-Key) that may be used for these keys, or as an operator. "
            + "Limits go down while the service is overloaded, and up only while it reports that it has room. "
            + "A report counts for one minute."
    )
    public void reportHealth(@Valid @RequestBody HealthReport report,
                             @RequestHeader(name = "X-Api-Key", required = false) String apiKey,
                             HttpServletRequest request) {
        // Without API keys anybody could raise the limits, so then it needs a login
        boolean byApiKey = apiKeys.isApiKeyRequired() && apiKeys.isValidApiKey(apiKey);
        // isUserInRole does not know that a super admin is an operator too
        if (!byApiKey && !request.isUserInRole("OPERATOR") && !request.isUserInRole("SUPER_ADMIN")) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Send a valid API key as X-Api-Key, or sign in as an operator");
        }
        if (byApiKey && (!addressRules.isIpAllowed(addresses.getClientIpAddress(request))
                || apiKeys.isOutOfScope(apiKey, report.keys()))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "This API key may not be used for these keys");
        }
        if (!limits.isEnabled()) {
            throw new ApiException(HttpStatus.CONFLICT, "Adaptive limits are turned off (ratelimiter.adaptive.enabled)");
        }
        limits.reportHealth(report);
    }

    @GetMapping("/health")
    @Operation(summary = "The health that protected services reported in the last minute")
    public List<HealthReport> health() {
        return limits.currentHealth();
    }

    @GetMapping("/config")
    @Operation(summary = "The settings of adaptive limits")
    public AdaptiveSettings settings() {
        return limits.settings();
    }

    @GetMapping("/overrides")
    @Operation(summary = "The keys with a manual override")
    public Set<String> overriddenKeys() {
        return limits.keysWithManualLimit();
    }

    @GetMapping("/{key}/status")
    @Operation(summary = "The limits of a key right now, and why they are like that")
    public AdaptiveStatus status(@PathVariable("key") String key) {
        return limits.statusOf(key);
    }

    @PostMapping("/{key}/override")
    @Operation(summary = "Set the limit of a key by hand", description = "It comes before every other limit until it is removed")
    public void override(@PathVariable("key") String key, @Valid @RequestBody AdaptiveLimits.ManualLimit limit) {
        limits.setManualLimit(key, limit);
    }

    @DeleteMapping("/{key}/override")
    @Operation(summary = "Remove the limit set by hand")
    public void removeOverride(@PathVariable("key") String key) {
        limits.removeManualLimit(key);
    }
}
