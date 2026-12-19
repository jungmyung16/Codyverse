package com.codyverse.server.auth.handler;

import com.codyverse.server.auth.exception.DiscordAuthenticationException;
import com.codyverse.server.auth.session.LoginSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class OAuth2FailureHandler implements AuthenticationFailureHandler {

    private final String webOrigin;
    private final LoginSessions sessions;

    public OAuth2FailureHandler(@Value("${app.web-origin}") String webOrigin, LoginSessions sessions) {
        this.webOrigin = webOrigin;
        this.sessions = sessions;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String result = "failed";
        if (exception instanceof DiscordAuthenticationException discord) {
            // 재로그인 중 멤버 검증에 실패하면 이전 인증도 남기지 않는다.
            sessions.invalidate(request.getSession(false));
            if (discord.isNotMember()) {
                result = "not-member";
            }
        }
        response.sendRedirect(webOrigin + "/?auth=" + result);
    }
}
