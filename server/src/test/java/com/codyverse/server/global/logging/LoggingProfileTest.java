package com.codyverse.server.global.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.core.ConsoleAppender;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.logging.LoggingSystem;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = LoggingProfileSupport.LoggingOnly.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
abstract class LoggingProfileSupport {

    // 로그 설정만 로드하며 DB와 웹 서버의 자동 구성은 사용하지 않는다.
    static class LoggingOnly {
    }

    // Logback 초기화 상태는 같은 JVM의 다른 Spring 컨텍스트와 공유된다.
    @BeforeAll
    @AfterAll
    static void resetLoggingSystem() {
        LoggingSystem.get(LoggingProfileSupport.class.getClassLoader()).cleanUp();
    }

    static Level applicationLevel() {
        return ((Logger) LoggerFactory.getLogger(RequestLoggingFilter.class)).getEffectiveLevel();
    }

    static String consolePattern() {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        var console = (ConsoleAppender<?>) root.getAppender("CONSOLE");
        return ((PatternLayoutEncoder) console.getEncoder()).getPattern();
    }
}

@ActiveProfiles("local")
class LoggingProfileTest extends LoggingProfileSupport {

    @Test
    void localUsesDebugAndColorPattern() {
        assertThat(applicationLevel()).isEqualTo(Level.DEBUG);
        assertThat(consolePattern()).contains("%clr", "%X{traceId");
    }
}

@ActiveProfiles("prod")
class ProductionLoggingProfileTest extends LoggingProfileSupport {

    @Test
    void productionUsesInfoWithoutColorPattern() {
        assertThat(applicationLevel()).isEqualTo(Level.INFO);
        assertThat(consolePattern()).contains("%X{traceId").doesNotContain("%clr");
    }
}
