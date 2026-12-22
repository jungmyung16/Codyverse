package com.codyverse.server.auth.session;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.global.exception.BusinessException;
import com.codyverse.server.global.exception.ErrorCode;
import com.codyverse.server.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.util.Collections;
import java.util.List;

@RestController
@Profile("local & !prod")
@ConditionalOnProperty(name = "app.local-test-login.enabled", havingValue = "true")
public class LocalTestLoginController {

    public static final String PATH = "/api/dev/login";

    private final UserService users;
    private final LoginSessions sessions;
    private final String origin;
    private final HttpSessionSecurityContextRepository securityContexts = new HttpSessionSecurityContextRepository();

    public LocalTestLoginController(UserService users, LoginSessions sessions,
                                    @Value("${app.web-origin}") String origin) {
        this.users = users;
        this.sessions = sessions;
        this.origin = origin;
    }

    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    SessionController.SessionInfo login(@Valid @RequestBody TestLoginRequest body,
                                        HttpServletRequest request, HttpServletResponse response) {
        if (!InetAddress.ofLiteral(request.getRemoteAddr()).isLoopbackAddress()
                || !List.of(origin).equals(Collections.list(request.getHeaders(HttpHeaders.ORIGIN)))) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        var user = users.registerOrUpdate("test:" + body.testUser(), body.testUser());
        var principal = new CodyversePrincipal(user.getId(), user.getDisplayName());
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities());

        // 기존 로그인에 연결된 소켓까지 정리하고 새 HTTP 세션에 인증을 저장한다.
        sessions.invalidate(request.getSession(false));
        var session = request.getSession(true);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        try {
            sessions.start(session);
            SecurityContextHolder.setContext(context);
            securityContexts.saveContext(context, request, response);
            return new SessionController.SessionInfo(principal.getName(), principal.displayName(),
                    sessions.expiresAt(session));
        } catch (RuntimeException ex) {
            SecurityContextHolder.clearContext();
            sessions.invalidate(session);
            throw ex;
        }
    }

    record TestLoginRequest(@NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9-]{0,31}") String testUser) {}
}
