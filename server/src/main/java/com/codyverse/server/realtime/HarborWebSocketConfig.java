package com.codyverse.server.realtime;

import com.codyverse.server.auth.session.LoginSessions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration(proxyBeanMethods = false)
@EnableWebSocket
public class HarborWebSocketConfig implements WebSocketConfigurer {

    private final LoginSessions sessions;
    private final String origin;
    private final HarborWebSocketHandler handler;

    public HarborWebSocketConfig(LoginSessions sessions, @Value("${app.web-origin}") String origin,
                                 HarborWebSocketHandler handler) {
        this.sessions = sessions;
        this.origin = origin;
        this.handler = handler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/harbor")
                .addInterceptors(new HarborHandshakeInterceptor(sessions, origin))
                .setAllowedOrigins(origin);
    }
}
