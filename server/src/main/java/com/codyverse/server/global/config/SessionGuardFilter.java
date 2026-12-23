package com.codyverse.server.global.config;

import com.codyverse.server.auth.session.LoginSessions;
import com.codyverse.server.global.exception.BusinessException;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.io.IOException;

final class SessionGuardFilter implements Filter {

    static final String LOGIN = "/oauth2/authorization/discord";
    static final String CALLBACK = "/login/oauth2/code/discord";

    private final LoginSessions sessions;
    private final SecurityErrorResponseWriter writer;
    private final RequestMatcher localLoginRequest;

    SessionGuardFilter(LoginSessions sessions, SecurityErrorResponseWriter writer, RequestMatcher localLoginRequest) {
        this.sessions = sessions;
        this.writer = writer;
        this.localLoginRequest = localLoginRequest;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest http = (HttpServletRequest) request;
        String path = http.getRequestURI().substring(http.getContextPath().length());
        if (!LOGIN.equals(path) && !CALLBACK.equals(path) && !localLoginRequest.matches(http)) {
            try {
                sessions.verifyRequest(http);
            } catch (BusinessException ex) {
                writer.write((HttpServletResponse) response, ex.getErrorCode());
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
