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

    public HarborWebSocketConfig(LoginSessions sessions, @Value("${app.web-origin}") String origin) {
        this.sessions = sessions;
        this.origin = origin;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(new HarborWebSocketHandler(), "/ws/harbor")
                .addInterceptors(new HarborHandshakeInterceptor(sessions, origin))
                .setAllowedOrigins(origin);
    }
}
