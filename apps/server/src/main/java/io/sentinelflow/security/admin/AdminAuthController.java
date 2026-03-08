package io.sentinelflow.security.admin;

import io.sentinelflow.ratelimit.InMemoryRateLimiterBackend;
import io.sentinelflow.ratelimit.RateLimitAlgorithm;
import io.sentinelflow.ratelimit.RateLimitConfig;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Controller for admin authentication operations.
 */
@RestController
@RequestMapping("/admin/auth")
public class AdminAuthController {

    private static final Logger logger = LoggerFactory.getLogger(AdminAuthController.class);

    private final AdminTokenService tokenService;
    private final AdminUserStore userStore;
    // shortcut: counted per instance, move to Redis if admin login must be limited across replicas
    private final InMemoryRateLimiterBackend loginAttempts = new InMemoryRateLimiterBackend();
    private final RateLimitConfig loginLimit = new RateLimitConfig(10, 10, 120_000, RateLimitAlgorithm.FIXED_WINDOW);
    // Checked for unknown users too, so response time does not reveal which usernames exist.
    private final String unknownUserHash = new BCryptPasswordEncoder().encode(UUID.randomUUID().toString());

    public AdminAuthController(AdminTokenService tokenService, AdminUserStore userStore) {
        this.tokenService = tokenService;
        this.userStore = userStore;
    }

    /**
     * Exchange credentials for a JWT token.
     * This endpoint is public (no authentication required).
     */
    @PostMapping("/token")
    public ResponseEntity<Map<String, Object>> login(@Valid @RequestBody LoginRequest request,
                                                     HttpServletRequest httpRequest) {
        if (!loginAttempts.getRateLimiter(httpRequest.getRemoteAddr(), loginLimit).tryConsume(1)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "60")
                .body(Map.of("error", "Too many login attempts"));
        }

        Optional<AdminPrincipal> principalOpt = userStore.findByUsername(request.username());

        String passwordHash = principalOpt.map(AdminPrincipal::passwordHash).orElse(unknownUserHash);

        if (!userStore.validatePassword(request.password(), passwordHash) || principalOpt.isEmpty()) {
            logger.warn("Failed login attempt for user: {}", request.username());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Invalid credentials"));
        }

        String token = tokenService.issueToken(principalOpt.get());
        logger.info("Successful login for user: {}", request.username());

        return ResponseEntity.ok(Map.of(
            "token", token,
            "type", "Bearer"
        ));
    }

    /**
     * Introspect the current authentication — debugging endpoint.
     */
    @GetMapping("/whoami")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> whoami(@AuthenticationPrincipal Jwt jwt) {
        @SuppressWarnings("unchecked")
        List<String> roles = (List<String>) jwt.getClaim("roles");

        String issuer = jwt.getClaimAsString("iss");
        Instant expiresAt = jwt.getExpiresAt();

        return ResponseEntity.ok(Map.of(
            "username", jwt.getSubject(),
            "roles", roles != null ? roles : List.of(),
            "issuer", issuer != null ? issuer : "",
            "expiresAt", expiresAt != null ? expiresAt.toString() : ""
        ));
    }

    /**
     * Login request payload.
     */
    public record LoginRequest(
        @NotBlank @Size(max = 100) @Pattern(regexp = "\\P{Cntrl}*") String username,
        @NotBlank @Size(max = 200) String password) {}

    @PreDestroy
    void shutdown() {
        loginAttempts.shutdown();
    }
}
