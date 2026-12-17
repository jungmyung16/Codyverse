package com.codyverse.server.auth.handler;

import com.codyverse.server.auth.exception.DiscordAuthenticationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class OAuth2FailureHandler implements AuthenticationFailureHandler {

    private final String webOrigin;

    public OAuth2FailureHandler(@Value("${app.web-origin}") String webOrigin) {
        this.webOrigin = webOrigin;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String result = "failed";
        if (exception instanceof DiscordAuthenticationException discord) {
            // 재로그인 중 멤버 검증에 실패하면 이전 인증도 남기지 않는다.
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            if (discord.isNotMember()) {
                result = "not-member";
            }
        }
        response.sendRedirect(webOrigin + "/?auth=" + result);
    }
}
