package io.sentinelflow.ratelimit.api;

import io.sentinelflow.ratelimit.RateLimiterService;
import io.sentinelflow.ratelimit.SavedLimits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import jakarta.validation.Valid;
import java.util.List;

/**
 * Admin controller for managing rate limits and monitoring system state.
 */
@RestController
@RequestMapping("/admin")
@Tag(name = "admin-controller", description = "Administrative operations for rate limiter management")
public class AdminController {

    private final RateLimiterService rateLimiterService;
    private final SavedLimits savedLimits;

    public AdminController(RateLimiterService rateLimiterService,
                          SavedLimits savedLimits) {
        this.rateLimiterService = rateLimiterService;
        this.savedLimits = savedLimits;
    }

    /**
     * Get current limits for a specific key.
     */
    @GetMapping("/limits/{key}")
    @PreAuthorize("hasRole('VIEWER')")
    @Operation(summary = "Get rate limit configuration for a specific key",
               description = "Retrieves the current rate limiting configuration for the specified key")
    @ApiResponse(responseCode = "200",
                description = "Configuration found",
                content = @Content(mediaType = "application/json",
                                 schema = @Schema(implementation = AdminLimitResponse.class)))
    public ResponseEntity<AdminLimitResponse> getKeyLimits(
            @Parameter(description = "Rate limiting key", required = true, example = "user:123")
            @PathVariable("key") String key) {
        return ResponseEntity.ok(new AdminLimitResponse(key, rateLimiterService.getKeyConfiguration(key)));
    }

    /**
     * Update limits for a specific key.
     */
    @PutMapping("/limits/{key}")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Update rate limit configuration for a specific key",
               description = "Sets new rate limiting configuration for the specified key")
    @ApiResponses({
        @ApiResponse(responseCode = "200", 
                    description = "Configuration updated successfully",
                    content = @Content(mediaType = "application/json",
                                     schema = @Schema(implementation = AdminLimitResponse.class)))
    })
    public ResponseEntity<AdminLimitResponse> updateKeyLimits(
            @Parameter(description = "Rate limiting key", required = true, example = "user:123")
            @PathVariable("key") String key,
            @Parameter(description = "New rate limit configuration", required = true)
            @Valid @RequestBody AdminLimitRequest request) {
        savedLimits.putKey(key, request.toKeyConfig());
        // The bucket in use still has the old limits
        rateLimiterService.removeKey(key);
        return ResponseEntity.ok(new AdminLimitResponse(key, rateLimiterService.getKeyConfiguration(key)));
    }

    /**
     * Remove limits for a specific key.
     */
    @DeleteMapping("/limits/{key}")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Remove rate limit configuration for a specific key",
               description = "Removes custom rate limiting configuration for the specified key, reverting to default settings")
    @ApiResponses({
        @ApiResponse(responseCode = "200", 
                    description = "Configuration removed successfully"),
        @ApiResponse(responseCode = "404", 
                    description = "Key configuration not found")
    })
    public ResponseEntity<String> removeKeyLimits(
            @Parameter(description = "Rate limiting key", required = true, example = "user:123")
            @PathVariable("key") String key) {
        // Remove from configuration
        boolean configRemoved = savedLimits.removeKey(key);
        
        // Remove active bucket
        boolean bucketRemoved = rateLimiterService.removeKey(key);

        if (configRemoved || bucketRemoved) {
            return ResponseEntity.ok("Limits removed for key: " + HtmlUtils.htmlEscape(key));
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    /** The key is a parameter, because keys may contain a slash. */
    @PostMapping("/keys/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Start the counter of a key again",
               description = "Gives the key its full limit back at once. Its configuration stays.")
    public void resetCounter(@RequestParam("key") String key) {
        rateLimiterService.removeKey(key);
    }

    /**
     * List all active keys with statistics.
     */
    @GetMapping("/keys")
    @PreAuthorize("hasRole('VIEWER')")
    @Operation(summary = "List all active rate limiting keys",
               description = "Retrieves statistics for all currently active rate limiting keys")
    @ApiResponse(responseCode = "200", 
                description = "Active keys retrieved successfully",
                content = @Content(mediaType = "application/json",
                                 schema = @Schema(implementation = AdminKeysResponse.class)))
    public ResponseEntity<AdminKeysResponse> getAllKeys() {
        long now = System.currentTimeMillis();
        List<AdminKeyStats> keys = rateLimiterService.getBucketHolders().entrySet().stream()
            .map(entry -> {
                var holder = entry.getValue();
                return AdminKeyStats.of(entry.getKey(), holder.getConfig(), holder.getLastAccessTime(), now);
            })
            .toList();
        return ResponseEntity.ok(new AdminKeysResponse(keys));
    }
}
