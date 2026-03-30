package io.sentinelflow.platform.web;

import io.sentinelflow.history.ChangeLog;
import io.sentinelflow.history.ChangeLogFilter;
import io.sentinelflow.security.IpAddressExtractor;
import io.sentinelflow.security.SecurityFilter;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FilterConfiguration {

    private final SecurityFilter securityFilter;

    @Autowired
    public FilterConfiguration(SecurityFilter securityFilter) {
        this.securityFilter = securityFilter;
    }

    @Bean
    public FilterRegistrationBean<SecurityFilter> securityFilterRegistration() {
        FilterRegistrationBean<SecurityFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(securityFilter);
        registration.addUrlPatterns("/api/*", "/admin/*");
        registration.setOrder(1);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<ChangeLogFilter> changeLogFilterRegistration(ChangeLog changeLog,
            IpAddressExtractor addresses, ObjectMapper json) {
        // The default order is last, so after Spring Security
        return new FilterRegistrationBean<>(new ChangeLogFilter(changeLog, addresses, json));
    }
}