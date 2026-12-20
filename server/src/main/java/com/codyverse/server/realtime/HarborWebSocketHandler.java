package com.codyverse.server.realtime;

import com.codyverse.server.auth.session.LoginSessions.EndReason;
import com.codyverse.server.auth.session.LoginSessions.Login;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.function.Consumer;

final class HarborWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(HarborWebSocketHandler.class);
    private static final String LISTENER = HarborWebSocketHandler.class.getName() + ".listener";
    private static final String EXPIRED = "{\"type\":\"SESSION_EXPIRED\",\"payload\":{}}";

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) throws IOException {
        if (!(socket.getAttributes().get(HarborHandshakeInterceptor.LOGIN) instanceof Login login)) {
            socket.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        Consumer<EndReason> listener = reason -> terminate(socket, reason);
        socket.getAttributes().put(LISTENER, listener);
        login.subscribe(listener);
        if (!socket.isOpen()) {
            login.unsubscribe(listener);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        var attributes = socket.getAttributes();
        var listener = (Consumer<EndReason>) attributes.remove(LISTENER);
        if (listener != null && attributes.get(HarborHandshakeInterceptor.LOGIN) instanceof Login login) {
            login.unsubscribe(listener);
        }
    }

    private void terminate(WebSocketSession socket, EndReason reason) {
        try {
            if (reason == EndReason.EXPIRED && socket.isOpen()) {
                socket.sendMessage(new TextMessage(EXPIRED));
            }
        } catch (IOException | RuntimeException ex) {
            log.warn("세션 만료 알림을 전송하지 못했습니다.");
        } finally {
            try {
                if (socket.isOpen()) {
                    socket.close(CloseStatus.NORMAL);
                }
            } catch (IOException | RuntimeException ex) {
                log.warn("세션 종료 시 WebSocket을 닫지 못했습니다.");
            }
        }
    }
}
