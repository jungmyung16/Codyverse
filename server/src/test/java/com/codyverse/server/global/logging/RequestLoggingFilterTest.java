package com.codyverse.server.global.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestLoggingFilterTest {

    private final RequestLoggingFilter filter = new RequestLoggingFilter();
    private final Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>() {
        @Override
        protected void append(ILoggingEvent event) {
            // 필터가 MDC를 정리하기 전에 로그 시점의 값을 보관한다.
            event.prepareForDeferredProcessing();
            super.append(event);
        }
    };

    @BeforeEach
    void captureLogs() {
        events.start();
        logger.addAppender(events);
    }

    @AfterEach
    void cleanUp() {
        logger.detachAppender(events);
        events.stop();
        MDC.remove("traceId");
    }

    @Test
    void generatesIndependentIdsAndCorrelatesHeaderWithLog() throws Exception {
        for (int i = 0; i < 2; i++) {
            var request = new MockHttpServletRequest("GET", "/api/session");
            request.addHeader("X-Request-Id", "client-controlled");
            var response = new MockHttpServletResponse();

            filter.doFilter(request, response, (req, res) -> {
                assertThat(MDC.get("traceId")).isEqualTo(response.getHeader("X-Request-Id"));
                response.setStatus(401);
            });

            String id = response.getHeader("X-Request-Id");
            assertThat(UUID.fromString(id).toString()).isEqualTo(id);
            assertThat(MDC.get("traceId")).isNull();
            assertThat(events.list).hasSize(i + 1);
            ILoggingEvent event = events.list.get(i);
            assertThat(event.getMDCPropertyMap()).containsEntry("traceId", id);
            assertThat(event.getFormattedMessage()).matches("GET /api/session status=401 duration=\\d+ms");
        }
        assertThat(events.list).extracting(event -> event.getMDCPropertyMap().get("traceId"))
                .doesNotHaveDuplicates();
    }

    @Test
    void excludesCredentialsQueryCookiesAndBody() throws Exception {
        var request = new MockHttpServletRequest("GET", "/login/oauth2/code/discord");
        request.setQueryString("code=private-code&state=private-state");
        request.addHeader("Authorization", "Bearer private-token");
        request.setCookies(new Cookie("JSESSIONID", "private-session"));
        request.setContent("private-body".getBytes(StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> response.sendRedirect("/?auth=failed"));

        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage())
                    .matches("GET /login/oauth2/code/discord status=302 duration=\\d+ms");
            assertThat(event.getMDCPropertyMap().toString()).doesNotContain("private-");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest
    @CsvSource({
            "/api/answers/private-id, /api/answers/{answerId}",
            "/api/questions/private-id/answers, /api/questions/{questionId}/answers",
            "/private-id, UNMAPPED"
    })
    void hidesUnmappedPathValuesBeforeMvc(String uri, String expected) throws Exception {
        filter.doFilter(new MockHttpServletRequest("GET", uri), new MockHttpServletResponse(),
                (req, res) -> {});
        assertThat(events.list.getFirst().getFormattedMessage()).startsWith("GET " + expected + " status=");
    }

    @Test
    void usesMvcTemplateAndRestoresOuterTrace() throws Exception {
        MDC.put("traceId", "outer");
        var request = new MockHttpServletRequest("PATCH", "/items/private-id");
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) ->
                req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/items/{id}"));

        assertThat(events.list.getFirst().getFormattedMessage()).startsWith("PATCH /items/{id} status=200 ");
        assertThat(MDC.get("traceId")).isEqualTo("outer");
    }

    @Test
    void propagatesExceptionAndClearsTraceWithoutLoggingExceptionDetails() {
        IOException failure = new IOException("private-detail");
        var request = new MockHttpServletRequest("POST", "/logout");
        assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            throw failure;
        })).isSameAs(failure);

        assertThat(MDC.get("traceId")).isNull();
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).matches("POST /logout status=500 duration=\\d+ms");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }
}
