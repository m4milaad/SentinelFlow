package io.sentinelflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@SuppressWarnings("PMD.UseUtilityClass") // Spring makes an instance of it
public class SentinelFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(SentinelFlowApplication.class, args);
    }

}
