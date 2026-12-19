package com.codyverse.server.auth.session;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
public class SessionController {

    private final LoginSessions sessions;

    public SessionController(LoginSessions sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/api/session")
    SessionInfo current(@AuthenticationPrincipal CodyversePrincipal user, HttpServletRequest request) {
        return new SessionInfo(user.getName(), user.displayName(), sessions.expiresAt(request.getSession(false)));
    }

    @PostMapping("/api/session/activity")
    Expiration activity(HttpServletRequest request, HttpServletResponse response) {
        return new Expiration(sessions.recordActivity(request.getSession(false), response));
    }

    @GetMapping("/api/csrf")
    CsrfInfo csrf(CsrfToken token) {
        return new CsrfInfo(token.getHeaderName(), token.getToken());
    }

    record SessionInfo(String playerId, String displayName, Instant expiresAt) {}
    record Expiration(Instant expiresAt) {}
    record CsrfInfo(String headerName, String token) {}
}
