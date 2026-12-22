package com.codyverse.server.realtime;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.auth.session.LoginSessions;
import com.codyverse.server.global.exception.BusinessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.List;
import java.util.Map;

final class HarborHandshakeInterceptor implements HandshakeInterceptor {

    static final String LOGIN = LoginSessions.Login.class.getName();
    static final String PLAYER_ID = HarborHandshakeInterceptor.class.getName() + ".playerId";
    private final LoginSessions sessions;
    private final String origin;

    HarborHandshakeInterceptor(LoginSessions sessions, String origin) {
        this.sessions = sessions;
        this.origin = origin;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Map<String, Object> attributes) {
        // 출처가 없거나 여러 개이면 같은 호스트 요청이어도 허용하지 않는다.
        if (!List.of(origin).equals(request.getHeaders().get(HttpHeaders.ORIGIN))) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        if (!(request instanceof ServletServerHttpRequest servlet)
                || !(request.getPrincipal() instanceof Authentication auth)
                || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof CodyversePrincipal principal)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        try {
            attributes.put(LOGIN, sessions.verifiedLogin(servlet.getServletRequest()));
            attributes.put(PLAYER_ID, principal.playerId());
            return true;
        } catch (BusinessException ex) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler handler, Exception exception) {
    }
}
