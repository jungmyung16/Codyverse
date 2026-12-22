package com.codyverse.server.realtime;

import com.codyverse.server.auth.session.LoginSessions.EndReason;
import com.codyverse.server.auth.session.LoginSessions.Login;
import com.codyverse.server.avatar.dto.Equipment;
import com.codyverse.server.avatar.event.AvatarEquipmentSaved;
import com.codyverse.server.avatar.service.AvatarEquipmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

@Component
final class HarborWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(HarborWebSocketHandler.class);
    private static final String LISTENER = HarborWebSocketHandler.class.getName() + ".listener";
    private static final String EXPIRED = "{\"type\":\"SESSION_EXPIRED\",\"payload\":{}}";
    private final Map<String, WebSocketSession> connections = new ConcurrentHashMap<>();
    private final AvatarEquipmentService equipment;
    private final ObjectMapper json;

    HarborWebSocketHandler(AvatarEquipmentService equipment, ObjectMapper json) {
        this.equipment = equipment;
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) throws IOException {
        if (!(socket.getAttributes().get(HarborHandshakeInterceptor.LOGIN) instanceof Login login)
                || !(socket.getAttributes().get(HarborHandshakeInterceptor.PLAYER_ID) instanceof Long)) {
            socket.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        synchronized (socket) {
            Consumer<EndReason> listener = reason -> terminate(socket, reason);
            socket.getAttributes().put(LISTENER, listener);
            login.subscribe(listener);
            if (socket.isOpen()) {
                connections.put(socket.getId(), socket);
            }
            if (!socket.isOpen()) {
                detach(socket);
            }
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        detach(socket);
    }

    @SuppressWarnings("unchecked")
    private void detach(WebSocketSession socket) {
        connections.remove(socket.getId(), socket);
        var attributes = socket.getAttributes();
        var listener = (Consumer<EndReason>) attributes.remove(LISTENER);
        if (listener != null && attributes.get(HarborHandshakeInterceptor.LOGIN) instanceof Login login) {
            login.unsubscribe(listener);
        }
    }

    @EventListener
    synchronized void equipmentSaved(AvatarEquipmentSaved event) {
        Long playerId = event.playerId();
        boolean present = connections.values().stream().anyMatch(socket -> socket.isOpen()
                && playerId.equals(socket.getAttributes().get(HarborHandshakeInterceptor.PLAYER_ID)));
        if (!present) {
            return;
        }

        // 여러 저장의 후처리 순서가 달라져도 커밋된 최신 코디를 공유한다.
        Equipment latest = equipment.getEquipment(playerId);
        TextMessage message = new TextMessage(json.writeValueAsString(Map.of(
                "type", "EQUIPMENT_CHANGED", "payload", new EquipmentChange(playerId.toString(), latest))));
        for (WebSocketSession socket : connections.values()) {
            try {
                synchronized (socket) {
                    if (socket.isOpen() && connections.get(socket.getId()) == socket) {
                        socket.sendMessage(message);
                    }
                }
            } catch (IOException | RuntimeException ex) {
                log.warn("코디 변경 이벤트를 전송하지 못했습니다. socketId={}", socket.getId(), ex);
                synchronized (socket) {
                    detach(socket);
                    try {
                        if (socket.isOpen()) {
                            socket.close(CloseStatus.SERVER_ERROR);
                        }
                    } catch (IOException | RuntimeException closeError) {
                        log.warn("전송에 실패한 WebSocket을 닫지 못했습니다.", closeError);
                    }
                }
            }
        }
    }

    private record EquipmentChange(String playerId, Equipment equipment) {
    }

    private void terminate(WebSocketSession socket, EndReason reason) {
        synchronized (socket) {
            detach(socket);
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
}
