package io.sentinelflow.security.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * In-memory admin user store backed by application configuration.
 * Suitable for development and small deployments.
 */
@Component
public class InMemoryAdminUserStore implements AdminUserStore {

    private static final Logger logger = LoggerFactory.getLogger(InMemoryAdminUserStore.class);

    private final Map<String, AdminPrincipal> users = new ConcurrentHashMap<>();
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public InMemoryAdminUserStore(AdminSecurityProperties properties) {
        for (AdminSecurityProperties.UserDefinition userDef : properties.getUsers()) {
            Set<AdminRole> roles = userDef.getRoles().stream()
                .map(role -> AdminRole.valueOf(role.toUpperCase(Locale.ROOT)))
                .collect(Collectors.toSet());

            AdminPrincipal principal = new AdminPrincipal(
                userDef.getUsername(),
                roles,
                userDef.getPasswordHash()
            );
            users.put(userDef.getUsername(), principal);
            logger.info("Loaded admin user: {} with roles: {}", userDef.getUsername(), roles);
        }

        String password = properties.getBootstrapPassword();
        if (!StringUtils.hasText(password) && users.isEmpty()) {
            password = UUID.randomUUID().toString();
            logger.warn("No admin user configured. Generated password for '{}': {} (set ADMIN_PASSWORD to choose your own)",
                properties.getBootstrapUsername(), password);
        }
        if (StringUtils.hasText(password)) {
            users.putIfAbsent(properties.getBootstrapUsername(), new AdminPrincipal(
                properties.getBootstrapUsername(), Set.of(AdminRole.SUPER_ADMIN), passwordEncoder.encode(password)));
        }
    }

    @Override
    public Optional<AdminPrincipal> findByUsername(String username) {
        return Optional.ofNullable(users.get(username));
    }

    @Override
    public boolean validatePassword(String rawPassword, String encodedPassword) {
        return passwordEncoder.matches(rawPassword, encodedPassword);
    }
}
