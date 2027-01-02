package io.sentinelflow.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

/**
 * Serves the dashboard at /, when it was built into the application (examples/web-dashboard, see pom.xml).
 * The pages are public. All data they show needs a login.
 */
@Configuration
public class DashboardConfiguration implements WebMvcConfigurer {

    /** The routes in examples/web-dashboard/src/App.tsx, which the browser asks for when a page is reloaded. */
    static final List<String> PAGES = List.of("/", "/algorithms", "/configuration", "/scheduling", "/load-testing",
        "/analytics", "/api-keys", "/adaptive", "/changes", "/blocked", "/alerts");

    /** What a browser may load without a login. */
    public static final List<String> PUBLIC_PATHS = Stream.concat(PAGES.stream(),
        Stream.of("/index.html", "/assets/**", "/favicon.svg", "/robots.txt")).toList();

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        PAGES.forEach(page -> registry.addViewController(page).setViewName("forward:/index.html"));
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Their names change with their content
        registry.addResourceHandler("/assets/**").addResourceLocations("classpath:/static/assets/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
    }
}
