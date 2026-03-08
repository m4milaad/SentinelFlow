package io.sentinelflow.security.admin;

import io.sentinelflow.platform.web.DashboardConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.observation.SecurityObservationSettings;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.List;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;


/**
 * Spring Security configuration for admin authentication.
 * <p>
 * Reading configuration and metrics needs VIEWER, changing anything needs OPERATOR.
 * Open: login, the rate limit check (which validates its own API key), health and docs.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class AdminSecurityConfig {

    private static final Logger logger = LoggerFactory.getLogger(AdminSecurityConfig.class);

    /** The dashboard and Swagger UI load everything from this server. Both set styles from their scripts. */
    private static final String CONTENT_POLICY = "default-src 'self'; style-src 'self' 'unsafe-inline'; "
        + "img-src 'self' data:; object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'";

    private final AdminSecurityProperties properties;
    private final CorsConfigurationSource corsConfigurationSource;

    public AdminSecurityConfig(AdminSecurityProperties properties,
                               @Qualifier("corsConfigurationSource") CorsConfigurationSource corsConfigurationSource) {
        this.properties = properties;
        this.corsConfigurationSource = corsConfigurationSource;
    }

    /**
     * The checks look at the API key themselves, so they need none of the admin login. That also keeps the caller's
     * own token for the protected service, which a gateway passes on, from being taken for an admin token.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain checkFilterChain(HttpSecurity http) throws Exception {
        return http
            .securityMatcher("/api/ratelimit/check", "/api/ratelimit/gateway")
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .csrf(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .anonymous(AbstractHttpConfigurer::disable)
            .servletApi(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .build();
    }

    /** Metrics of every single security filter cost more time than they are worth: nothing here shows them. */
    @Bean
    public SecurityObservationSettings securityObservationSettings() {
        return SecurityObservationSettings.noObservations();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .csrf(AbstractHttpConfigurer::disable)
            .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_POLICY)))
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.POST, "/admin/auth/token",
                    "/api/ratelimit/adaptive/health").permitAll() // checks the API key or role itself
                .requestMatchers(HttpMethod.GET, DashboardConfiguration.PUBLIC_PATHS.toArray(String[]::new)).permitAll()
                .requestMatchers("/actuator", "/actuator/health/**", "/actuator/info", "/actuator/prometheus",
                    "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html", "/error").permitAll()
                .requestMatchers("/admin/auth/whoami").authenticated()
                .requestMatchers("/actuator/**").hasRole("SUPER_ADMIN")
                .requestMatchers(HttpMethod.GET, "/admin/**", "/api/**", "/metrics/**").hasRole("VIEWER")
                .anyRequest().hasRole("OPERATOR")
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt
                    .decoder(jwtDecoder())
                    .jwtAuthenticationConverter(jwtAuthenticationConverter())
                )
            );

        logger.info("Admin security configured with JWT authentication");
        return http.build();
    }

    @Bean
    public JwtDecoder jwtDecoder() {
        AdminSecurityProperties.Jwt jwt = properties.getJwt();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwt.secretKey())
            .macAlgorithm(MacAlgorithm.HS256)
            .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer(jwt.getIssuer()),
            new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                audience -> audience != null && audience.contains(jwt.getAudience()))));
        return decoder;
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter grantedAuthoritiesConverter = new JwtGrantedAuthoritiesConverter();
        // Roles are stored in "roles" claim as ["VIEWER", "OPERATOR", etc.]
        grantedAuthoritiesConverter.setAuthoritiesClaimName("roles");
        grantedAuthoritiesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(grantedAuthoritiesConverter);
        return converter;
    }

    @Bean
    public RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.fromHierarchy(
            "ROLE_SUPER_ADMIN > ROLE_OPERATOR\n" +
            "ROLE_OPERATOR > ROLE_VIEWER"
        );
    }
}
