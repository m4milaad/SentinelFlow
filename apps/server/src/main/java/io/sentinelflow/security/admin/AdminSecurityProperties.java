package io.sentinelflow.security.admin;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Configuration properties for admin authentication.
 * Bound to {@code sentinel.security.admin.*} in application properties.
 */
@Configuration
@ConfigurationProperties(prefix = "sentinel.security.admin")
public class AdminSecurityProperties {

    private static final Logger logger = LoggerFactory.getLogger(AdminSecurityProperties.class);

    /**
     * Authentication mode: jwt (default) or basic-legacy (deprecated).
     */
    private String authMode = "jwt";

    private Jwt jwt = new Jwt();

    private List<UserDefinition> users = new ArrayList<>();

    /** SUPER_ADMIN created at startup. The password is generated and logged if no admin is configured. */
    private String bootstrapUsername = "admin";
    private String bootstrapPassword;

    /** Without a configured key, sign with a random one: tokens then stop working after a restart. */
    @PostConstruct
    void generateMissingSigningKey() {
        if (jwt.signingKey == null || jwt.signingKey.isBlank()) {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            jwt.signingKey = HexFormat.of().formatHex(key);
            logger.warn("ADMIN_JWT_SIGNING_KEY is not set; using a random key. Admin tokens will not survive "
                + "a restart or work across several instances.");
        }
    }

    public String getBootstrapUsername() {
        return bootstrapUsername;
    }

    public void setBootstrapUsername(String bootstrapUsername) {
        this.bootstrapUsername = bootstrapUsername;
    }

    public String getBootstrapPassword() {
        return bootstrapPassword;
    }

    public void setBootstrapPassword(String bootstrapPassword) {
        this.bootstrapPassword = bootstrapPassword;
    }

    public String getAuthMode() {
        return authMode;
    }

    public void setAuthMode(String authMode) {
        this.authMode = authMode;
    }

    public Jwt getJwt() {
        return jwt;
    }

    public void setJwt(Jwt jwt) {
        this.jwt = jwt;
    }

    public List<UserDefinition> getUsers() {
        return users;
    }

    public void setUsers(List<UserDefinition> users) {
        this.users = users;
    }

    public static class Jwt {
        private String issuer = "traffic-sentinel";
        private String audience = "admin-api";
        /**
         * HMAC signing key, at least 32 bytes. Set via ADMIN_JWT_SIGNING_KEY env var.
         */
        private String signingKey;
        private Duration tokenTtl = Duration.ofHours(1);

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public String getAudience() {
            return audience;
        }

        public void setAudience(String audience) {
            this.audience = audience;
        }

        public String getSigningKey() {
            return signingKey;
        }

        public void setSigningKey(String signingKey) {
            this.signingKey = signingKey;
        }

        SecretKey secretKey() {
            byte[] key = signingKey == null ? new byte[0] : signingKey.getBytes(StandardCharsets.UTF_8);
            if (key.length < 32) {
                throw new IllegalStateException(
                    "sentinel.security.admin.jwt.signing-key must be at least 32 bytes. "
                        + "Set the ADMIN_JWT_SIGNING_KEY environment variable.");
            }
            return new SecretKeySpec(key, "HmacSHA256");
        }

        public Duration getTokenTtl() {
            return tokenTtl;
        }

        public void setTokenTtl(Duration tokenTtl) {
            this.tokenTtl = tokenTtl;
        }
    }

    public static class UserDefinition {
        private String username;
        private String passwordHash;
        private List<String> roles = new ArrayList<>();

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPasswordHash() {
            return passwordHash;
        }

        public void setPasswordHash(String passwordHash) {
            this.passwordHash = passwordHash;
        }

        public List<String> getRoles() {
            return roles;
        }

        public void setRoles(List<String> roles) {
            this.roles = roles;
        }
    }
}
