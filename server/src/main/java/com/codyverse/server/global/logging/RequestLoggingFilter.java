package com.codyverse.server.global.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);
    private static final String TRACE_ID = "traceId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceId = UUID.randomUUID().toString();
        String previousTraceId = MDC.get(TRACE_ID);
        long started = System.nanoTime();
        MDC.put(TRACE_ID, traceId);
        try {
            response.setHeader("X-Request-Id", traceId);
            logRequest(request, response, filterChain, started);
        } finally {
            if (previousTraceId == null) {
                MDC.remove(TRACE_ID);
            } else {
                MDC.put(TRACE_ID, previousTraceId);
            }
        }
    }

    private void logRequest(HttpServletRequest request, HttpServletResponse response,
                            FilterChain filterChain, long started) throws ServletException, IOException {
        boolean completed = false;
        try {
            filterChain.doFilter(request, response);
            completed = true;
        } finally {
            int status = response.getStatus();
            if (!completed && !response.isCommitted() && status < 400) {
                status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
            }
            long duration = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            log.info("{} {} status={} duration={}ms", method(request), route(request), status, duration);
        }
    }

    private String method(HttpServletRequest request) {
        String method = request.getMethod();
        return switch (method) {
            case "GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE", "CONNECT" -> method;
            default -> "OTHER";
        };
    }

    private String route(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern != null) {
            return pattern.toString();
        }

        // MVC 매핑 전 보안 필터에서 끝나는 요청도 명세에 있는 경로 형식만 기록한다.
        String path = request.getRequestURI();
        if (path.matches("/api/questions/[^/]+/answers")) {
            return "/api/questions/{questionId}/answers";
        }
        if (path.matches("/api/answers/[^/]+")) {
            return "/api/answers/{answerId}";
        }
        return switch (path) {
            case "/oauth2/authorization/discord", "/login/oauth2/code/discord", "/logout",
                    "/api/session", "/api/csrf", "/api/dev/login", "/api/harbor/entry", "/api/avatar/items",
                    "/api/avatar/equipment", "/api/questions/today", "/ws/harbor" -> path;
            default -> "UNMAPPED";
        };
    }
}
