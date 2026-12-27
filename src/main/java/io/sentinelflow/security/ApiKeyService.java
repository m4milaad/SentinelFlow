package io.sentinelflow.security;

import io.sentinelflow.config.SecurityConfiguration;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.stream.IntStream;

@Service
public class ApiKeyService {

    private static final Logger logger = LoggerFactory.getLogger(ApiKeyService.class);

    private final SecurityConfiguration securityConfiguration;
    private final ApiKeyRegistry registry;

    @Autowired
    public ApiKeyService(SecurityConfiguration securityConfiguration, ApiKeyRegistry registry) {
        this.securityConfiguration = securityConfiguration;
        this.registry = registry;
    }

    @PostConstruct
    void warnIfNoKeys() {
        if (isApiKeyRequired() && securityConfiguration.getApiKeys().getValidKeys().isEmpty()) {
            logger.warn("API_KEYS is empty: rate limit checks get 401 unless they use an API key made in the dashboard.");
        }
    }

    /**
     * Validates an API key if API key authentication is enabled
     * @param apiKey the API key to validate
     * @return true if the API key is valid or if API key authentication is disabled, false otherwise
     */
    public boolean isValidApiKey(String apiKey) {
        if (!securityConfiguration.getApiKeys().isEnabled()) {
            return true; // API key validation is disabled
        }

        if (!StringUtils.hasText(apiKey)) {
            return false; // API key is required when enabled
        }

        // Compare in constant time so response timing does not leak the key.
        byte[] candidate = apiKey.getBytes(StandardCharsets.UTF_8);
        boolean valid = false;
        for (String validKey : securityConfiguration.getApiKeys().getValidKeys()) {
            valid |= MessageDigest.isEqual(validKey.getBytes(StandardCharsets.UTF_8), candidate);
        }
        return valid || registry.find(apiKey) != null;
    }

    /** Whether an API key is limited to other rate limit keys than this one. Keys from API_KEYS are not limited. */
    public boolean isOutOfScope(String apiKey, String rateLimitKey) {
        if (!isApiKeyRequired() || !StringUtils.hasText(apiKey)) {
            return false;
        }
        ApiKey managed = registry.find(apiKey);
        return managed != null && !managed.allows(rateLimitKey);
    }

    /** The id to record a caller under, or null without a valid API key. Never the secret itself. */
    public String idOf(String apiKey) {
        if (!StringUtils.hasText(apiKey)) {
            return null;
        }
        ApiKey managed = registry.find(apiKey);
        if (managed != null) {
            return managed.id();
        }
        int position = securityConfiguration.getApiKeys().getValidKeys().indexOf(apiKey);
        return position >= 0 ? configuredId(position) : null;
    }

    /** Ids for the keys from API_KEYS, in their order. */
    public List<String> configuredIds() {
        return IntStream.range(0, securityConfiguration.getApiKeys().getValidKeys().size())
            .mapToObj(ApiKeyService::configuredId).toList();
    }

    private static String configuredId(int position) {
        return "configured-" + (position + 1);
    }

    /**
     * Checks if API key authentication is required
     * @return true if API key authentication is enabled
     */
    public boolean isApiKeyRequired() {
        return securityConfiguration.getApiKeys().isEnabled();
    }
}