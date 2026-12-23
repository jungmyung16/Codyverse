package com.codyverse.server.auth.handler;

import com.codyverse.server.auth.session.LoginSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class OAuth2SuccessHandler implements AuthenticationSuccessHandler {

    private final String successUrl;
    private final LoginSessions sessions;

    public OAuth2SuccessHandler(@Value("${app.web-origin}") String webOrigin, LoginSessions sessions) {
        this.successUrl = webOrigin + "/?auth=ok";
        this.sessions = sessions;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        sessions.start(request.getSession());
        response.sendRedirect(successUrl);
    }
}
