package io.sentinelflow.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class LogFormatTest {

    private final String config = new ClassPathResource("logback-spring.xml").getContentAsString(StandardCharsets.UTF_8);

    LogFormatTest() throws IOException {
    }

    @Test
    void textFromACallerCannotPassForALogEntry() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        PatternLayout layout = new PatternLayout();
        layout.setContext(context);
        layout.setPattern(config.replaceAll("(?s).*<pattern>(%d.*?)</pattern>.*", "$1"));
        layout.start();

        String log = layout.doLayout(new LoggingEvent("test", context.getLogger("test"), Level.WARN,
            "Rejected key={}", new IllegalStateException("b\n12:00:00.000 [main] INFO forged"),
            new Object[] {"a\r\n12:00:00.000 [main] INFO forged\n\nforged"}));

        assertThat(log.lines().skip(1)).isNotEmpty().allMatch(line -> line.isEmpty() || line.startsWith("    "));
        assertThat(log).contains("Rejected key=a", "LogFormatTest.java").containsOnlyOnce("IllegalStateException: b").endsWith(System.lineSeparator());
    }

    @Test
    void productionLogsJson() {
        assertThat(new ClassPathResource("application-production.properties").exists()).isTrue();
        assertThat(config).containsPattern("(?s)<springProfile name=\"production\">((?!</springProfile>).)*<appender-ref ref=\"CONSOLE_JSON\"/>");
    }
}
