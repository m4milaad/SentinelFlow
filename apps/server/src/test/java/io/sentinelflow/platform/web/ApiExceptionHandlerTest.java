package io.sentinelflow.platform.web;

import io.sentinelflow.monitoring.MetricsController;
import io.sentinelflow.monitoring.MetricsService;
import io.sentinelflow.security.abuse.AbuseMitigationController;
import io.sentinelflow.security.admin.AdminAuthController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.HandlerTypePredicate;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiExceptionHandlerTest {

    private final MetricsService service = mock(MetricsService.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new MetricsController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void shouldSanitizeIllegalArgumentExceptions() throws Exception {
        when(service.getMetrics()).thenThrow(new IllegalArgumentException("internal validation detail"));
        mockMvc.perform(get("/metrics"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("Invalid request"));
    }

    @Test
    void shouldSanitizeUnexpectedExceptions() throws Exception {
        when(service.getMetrics()).thenThrow(new RuntimeException("stack-trace-worthy detail"));
        mockMvc.perform(get("/metrics"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("Internal server error"));
    }

    @Test
    void coversAllControllersButTheTwoWhereSpringSecurityAnswers() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        var advice = AnnotatedElementUtils.getMergedAnnotation(ApiExceptionHandler.class, RestControllerAdvice.class);
        var covered = HandlerTypePredicate.builder()
                .basePackage(advice.basePackages()).assignableType(advice.assignableTypes()).build();

        Set<Class<?>> notCovered = scanner.findCandidateComponents("io.sentinelflow").stream()
                .<Class<?>>map(bean -> ClassUtils.resolveClassName(bean.getBeanClassName(), null))
                .filter(controller -> !covered.test(controller))
                .collect(Collectors.toSet());

        assertEquals(Set.of(AdminAuthController.class, AbuseMitigationController.class), notCovered);
    }
}
