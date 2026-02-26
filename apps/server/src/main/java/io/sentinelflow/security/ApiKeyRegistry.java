package io.sentinelflow.security;

import io.sentinelflow.platform.storage.SharedStore;
import io.sentinelflow.platform.web.ApiException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * API keys that are made, replaced and deleted while the server runs, next to the fixed ones from API_KEYS.
 * Checks use a copy in memory, so a change reaches other instances within a few seconds.
 */
@Service
public class ApiKeyRegistry {

    /** The secret is returned only here and never again. */
    public record NewApiKey(ApiKey apiKey, String secret) {}

    private static final Logger logger = LoggerFactory.getLogger(ApiKeyRegistry.class);
    private static final String HASH = "api-keys";

    private final SharedStore store;
    private final ObjectMapper json;
    private final SecureRandom random = new SecureRandom();
    private volatile Map<String, ApiKey> byHash = Map.of();
    private boolean loadFailed;

    public ApiKeyRegistry(SharedStore store, ObjectMapper json) {
        this.store = store;
        this.json = json;
    }

    /** With Redis down the last known keys stay valid. */
    @PostConstruct
    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void reload() {
        try {
            load();
            loadFailed = false;
        } catch (DataAccessException e) {
            if (!loadFailed) {
                logger.warn("Could not load the API keys, keeping the {} known ones: {}", byHash.size(), e.getMessage());
            }
            loadFailed = true;
        }
    }

    private synchronized void load() {
        Map<String, ApiKey> loaded = new HashMap<>();
        store.entries(HASH).forEach((id, value) -> {
            try {
                ApiKey key = json.readValue(value, ApiKey.class);
                loaded.put(key.hash(), key);
            } catch (JacksonException e) {
                logger.warn("Ignoring the unreadable API key {}", id);
            }
        });
        byHash = loaded;
    }

    /** @return the usable key with this secret, or null */
    public ApiKey find(String secret) {
        ApiKey key = byHash.get(hash(secret));
        return key != null && key.usableAt(Instant.now()) ? key : null;
    }

    public List<ApiKey> list() {
        load();
        return byHash.values().stream().sorted(Comparator.comparing(ApiKey::createdAt).reversed()).toList();
    }

    public NewApiKey create(String name, Instant expiresAt) {
        return create(name, expiresAt, List.of());
    }

    public NewApiKey create(String name, Instant expiresAt, List<String> patterns) {
        if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The end date must be in the future");
        }
        return save(UUID.randomUUID().toString(), name, Instant.now(), expiresAt, true, patterns);
    }

    /** Gives the key a new secret. The old one stops working. */
    public NewApiKey regenerate(String id) {
        ApiKey old = get(id);
        return save(id, old.name(), old.createdAt(), old.expiresAt(), old.enabled(), old.patterns());
    }

    public ApiKey setEnabled(String id, boolean enabled) {
        return change(id, enabled, null);
    }

    /** Changes the values that are not null. */
    public ApiKey change(String id, Boolean enabled, List<String> patterns) {
        ApiKey old = get(id);
        ApiKey changed = new ApiKey(id, old.name(), old.hint(), old.hash(), old.createdAt(), old.expiresAt(),
            enabled != null ? enabled : old.enabled(), patterns != null ? patterns : old.patterns());
        put(changed);
        return changed;
    }

    public void delete(String id) {
        if (!store.remove(HASH, id)) {
            throw notFound();
        }
        load();
    }

    private NewApiKey save(String id, String name, Instant createdAt, Instant expiresAt, boolean enabled,
                           List<String> patterns) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String secret = "sf_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String hint = secret.substring(0, 7) + "…" + secret.substring(secret.length() - 4);
        ApiKey key = new ApiKey(id, name, hint, hash(secret), createdAt, expiresAt, enabled, patterns);
        put(key);
        return new NewApiKey(key, secret);
    }

    private void put(ApiKey key) {
        store.put(HASH, key.id(), json.writeValueAsString(key));
        load();
    }

    private ApiKey get(String id) {
        return list().stream().filter(key -> key.id().equals(id)).findFirst().orElseThrow(ApiKeyRegistry::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "This API key does not exist any more");
    }

    /** A fast hash is enough here: the secrets are 256 random bits, not passwords. */
    static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
