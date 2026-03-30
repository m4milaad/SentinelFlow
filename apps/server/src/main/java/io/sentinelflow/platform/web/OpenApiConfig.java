package io.sentinelflow.platform.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI(ObjectProvider<BuildProperties> buildProperties) {
        BuildProperties build = buildProperties.getIfAvailable();
        return new OpenAPI()
                .info(new Info()
                        .title("SentinelFlow API")
                        .description("SentinelFlow - High-performance sentinelflow and abuse mitigation engine with Redis support, " +
                                   "featuring configurable capacity and refill rates, thread-safe operations, " +
                                   "real-time observability, and administrative controls.")
                        .version(build != null ? build.getVersion() : "dev")
                        .contact(new Contact()
                                .name("SentinelFlow")
                                .url("https://github.com/m4milaad/SentinelFlow"))
                        .license(new License()
                                .name("Apache License 2.0")
                                .url("https://www.apache.org/licenses/LICENSE-2.0")))
                .servers(List.of(
                        new Server().url("http://localhost:8080").description("Development server"),
                        new Server().url("/").description("Current server")
                ));
    }
}