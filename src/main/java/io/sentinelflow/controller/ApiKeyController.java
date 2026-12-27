package io.sentinelflow.controller;

import io.sentinelflow.history.AccessLog;
import io.sentinelflow.history.ChangeLog;
import io.sentinelflow.history.TrafficHistory;
import io.sentinelflow.history.TrafficReport.Point;
import io.sentinelflow.history.TrafficReport.Totals;
import io.sentinelflow.security.ApiKey;
import io.sentinelflow.security.ApiKeyRegistry;
import io.sentinelflow.security.ApiKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin")
@Tag(name = "api-key-controller", description = "API keys that callers send, what they were used for, and who changed settings")
public class ApiKeyController {

    /**
     * @param managed  false for the keys from API_KEYS, which can only be changed there
     * @param usage    the last 30 days
     * @param patterns the rate limit keys it may be used for. Empty = every key
     */
    public record ApiKeyView(String id, String name, String hint, Instant createdAt, Instant expiresAt, boolean enabled,
                             boolean managed, Instant lastUsedAt, Totals usage, List<String> patterns) {
        public ApiKeyView {
            patterns = patterns == null ? null : List.copyOf(patterns);
        }
    }

    public record NewApiKeyRequest(@NotBlank @Size(max = 100) String name, Instant expiresAt,
                                   @Size(max = 50) List<@NotBlank @Size(max = 200) String> patterns) {
        public NewApiKeyRequest {
            patterns = patterns == null ? null : List.copyOf(patterns);
        }
    }

    public record NewApiKeyResponse(String id, String name, String secret) {}

    /** Values that are left out stay as they are. */
    public record ApiKeyChange(Boolean enabled, @Size(max = 50) List<@NotBlank @Size(max = 200) String> patterns) {
        public ApiKeyChange {
            patterns = patterns == null ? null : List.copyOf(patterns);
        }
    }

    private final ApiKeyRegistry registry;
    private final ApiKeyService apiKeyService;
    private final TrafficHistory history;
    private final AccessLog accessLog;
    private final ChangeLog changeLog;

    public ApiKeyController(ApiKeyRegistry registry, ApiKeyService apiKeyService, TrafficHistory history,
                            AccessLog accessLog, ChangeLog changeLog) {
        this.registry = registry;
        this.apiKeyService = apiKeyService;
        this.history = history;
        this.accessLog = accessLog;
        this.changeLog = changeLog;
    }

    @GetMapping("/api-keys")
    @Operation(summary = "List the API keys", description = "Never contains the secrets, only a hint to recognise them by")
    public List<ApiKeyView> list() {
        List<ApiKey> managed = registry.list();
        List<String> configured = apiKeyService.configuredIds();
        List<String> ids = new ArrayList<>(configured);
        managed.forEach(key -> ids.add(key.id()));
        Map<String, Totals> usage = history.apiKeyTotals(ids);
        Map<String, String> lastUsed = history.apiKeysLastUsed();

        List<ApiKeyView> views = new ArrayList<>();
        for (ApiKey key : managed) {
            views.add(new ApiKeyView(key.id(), key.name(), key.hint(), key.createdAt(), key.expiresAt(), key.enabled(),
                true, instant(lastUsed.get(key.id())), usage.get(key.id()), key.patterns()));
        }
        for (int i = 0; i < configured.size(); i++) {
            String id = configured.get(i);
            views.add(new ApiKeyView(id, "Key " + (i + 1) + " from API_KEYS", null, null, null, true,
                false, instant(lastUsed.get(id)), usage.get(id), List.of()));
        }
        return views;
    }

    @PostMapping("/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an API key", description = "The secret is in this response only")
    public NewApiKeyResponse create(@Valid @RequestBody NewApiKeyRequest request) {
        return response(registry.create(request.name().trim(), request.expiresAt(), request.patterns()));
    }

    @PostMapping("/api-keys/{id}/regenerate")
    @Operation(summary = "Give an API key a new secret", description = "The old secret stops working within 5 seconds on every instance")
    public NewApiKeyResponse regenerate(@PathVariable("id") String id) {
        return response(registry.regenerate(id));
    }

    @PatchMapping("/api-keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Turn an API key on or off, or change the rate limit keys it may be used for")
    public void change(@PathVariable("id") String id, @Valid @RequestBody ApiKeyChange change) {
        if (change.enabled() == null && change.patterns() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Nothing to change");
        }
        registry.change(id, change.enabled(), change.patterns());
    }

    @DeleteMapping("/api-keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete an API key")
    public void delete(@PathVariable("id") String id) {
        registry.delete(id);
    }

    @GetMapping("/api-keys/{id}/usage")
    @Operation(summary = "Requests made with an API key in the last 7 days")
    public List<Point> usage(@PathVariable("id") String id) {
        return history.apiKeyUsage(id);
    }

    @GetMapping("/access-log")
    @Operation(summary = "The latest rate limit checks, newest first")
    public List<AccessLog.Entry> accessLog(
            @RequestParam(name = "apiKeyId", required = false) String apiKeyId,
            @RequestParam(name = "key", required = false) String key,
            @RequestParam(name = "status", required = false) Integer status,
            @RequestParam(name = "limit", defaultValue = "100") @Min(1) @Max(1000) int limit) {
        return accessLog.find(apiKeyId, key, status, limit);
    }

    @GetMapping("/changes")
    @Operation(summary = "The latest changes people made, newest first", description = "Who, when, and what was sent. Never contains secrets")
    public List<ChangeLog.Change> changes(
            @RequestParam(name = "user", required = false) String user,
            @RequestParam(name = "path", required = false) String path,
            @RequestParam(name = "limit", defaultValue = "100") @Min(1) @Max(1000) int limit) {
        return changeLog.find(user, path, limit);
    }

    private static NewApiKeyResponse response(ApiKeyRegistry.NewApiKey created) {
        return new NewApiKeyResponse(created.apiKey().id(), created.apiKey().name(), created.secret());
    }

    private static Instant instant(String text) {
        return text != null ? Instant.parse(text) : null;
    }
}
