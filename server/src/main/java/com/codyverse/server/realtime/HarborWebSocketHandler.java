package com.codyverse.server.realtime;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.auth.session.LoginSessions.EndReason;
import com.codyverse.server.auth.session.LoginSessions.Login;
import com.codyverse.server.avatar.dto.Appearance;
import com.codyverse.server.global.exception.ErrorCode;
import com.codyverse.server.avatar.event.AvatarEquipmentSaved;
import com.codyverse.server.avatar.service.AvatarEquipmentService;
import com.codyverse.server.chat.ChatChannel;
import com.codyverse.server.chat.ChatRateLimiter;
import com.codyverse.server.harbor.Direction;
import com.codyverse.server.harbor.HarborMap;
import com.codyverse.server.harbor.HarborPlayer;
import com.codyverse.server.harbor.MovementBudget;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;

@Component
final class HarborWebSocketHandler extends TextWebSocketHandler {

    private static final String CONNECTION = HarborConnection.class.getName();
    private static final Duration GRACE = Duration.ofSeconds(5);
    private static final long MAX_SEQUENCE = 9_007_199_254_740_991L;
    private static final double NEARBY_RADIUS = 128;
    private static final int MAX_CHAT_BODY_LENGTH = 200;
    private static final int MAX_REQUEST_ID_LENGTH = 128;

    private final HarborMap map;
    private final ObjectMapper json;
    private final Clock clock;
    private final TaskScheduler scheduler;
    private final AvatarEquipmentService equipment;
    private final Map<Long, Participant> players = new LinkedHashMap<>();
    private final ChatRateLimiter chatRateLimiter = new ChatRateLimiter();

    HarborWebSocketHandler(HarborMap map, ObjectMapper json, Clock clock,
                           @Qualifier("harborGraceScheduler") TaskScheduler scheduler,
                           AvatarEquipmentService equipment) {
        this.map = map;
        this.json = json;
        this.clock = clock;
        this.scheduler = scheduler;
        this.equipment = equipment;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) throws IOException {
        if (!(socket.getAttributes().get(HarborHandshakeInterceptor.LOGIN) instanceof Login login)
                || !(socket.getAttributes().get(HarborHandshakeInterceptor.PLAYER) instanceof CodyversePrincipal principal)) {
            socket.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        var connection = new HarborConnection(socket, principal, login, this::loginEnded);
        socket.getAttributes().put(CONNECTION, connection);
        connection.start(this::disconnected);
        login.subscribe(connection.loginListener);
        synchronized (this) {
            // 종료 콜백이 구독 직전 또는 도중에 도착할 수 있다.
            if (connection.retired) {
                retireConnection(connection);
                return;
            }
            if (connection.disconnected || !socket.isOpen()) {
                retireConnection(connection);
                connection.abort(CloseStatus.NORMAL);
                return;
            }
            EndReason reason = login.endReason();
            if (reason != null) {
                endLogin(connection, reason);
                return;
            }
            enter(connection);
        }
    }

    private void enter(HarborConnection connection) {
        Instant now = clock.instant();
        long id = connection.principal.playerId();
        Appearance saved = equipment.getAppearance(id);
        // DB 조회 중에 로그인이나 소켓이 종료되면 기존 아바타를 교체하지 않는다.
        EndReason reason = connection.login.endReason();
        if (reason != null) {
            endLogin(connection, reason);
            return;
        }
        if (!connection.socket.isOpen()) {
            retireConnection(connection);
            connection.abort(CloseStatus.NORMAL);
            return;
        }
        if (saved.avatarId() == null) {
            retireConnection(connection);
            connection.finish(event("ERROR", Map.of("code", ErrorCode.AVATAR_SELECTION_REQUIRED.name(),
                    "message", ErrorCode.AVATAR_SELECTION_REQUIRED.getMessage())), CloseStatus.POLICY_VIOLATION);
            return;
        }
        // 예약 작업이 늦게 실행되어도 유예가 지난 아바타는 입장 목록에 포함하지 않는다.
        for (Participant participant : List.copyOf(players.values())) {
            if (participant.deadline != null && !now.isBefore(participant.deadline)) {
                remove(participant, true);
            }
        }

        Participant previous = players.get(id);
        if (previous != null && previous.deadline != null && previous.connection.login != connection.login) {
            remove(previous, true);
            previous = null;
        }

        HarborPlayer player;
        if (previous == null) {
            HarborMap.Spawn spawn = map.chooseSpawn(players.values().stream().map(p -> p.player).toList());
            player = new HarborPlayer(connection.principal.getName(), connection.principal.displayName(),
                    spawn.x(), spawn.y(), spawn.direction(), false, saved.avatarId(), saved.equipment());
        } else {
            player = previous.player.at(previous.player.x(), previous.player.y(), previous.player.direction(), false)
                    .withAppearance(saved);
            remove(previous, false);
            if (previous.deadline == null) {
                previous.connection.finish(event("SESSION_REPLACED", Map.of()), CloseStatus.NORMAL);
            }
        }

        var participant = new Participant(connection, player, new MovementBudget(now));
        players.put(id, participant);
        List<HarborPlayer> others = players.values().stream().filter(p -> p != participant).map(p -> p.player).toList();
        connection.send(event("HARBOR_SNAPSHOT", Map.of("mapId", map.mapId(), "self", player, "players", others)));
        if (previous == null) {
            broadcastExcept(participant, event("PLAYER_JOINED", Map.of("player", player)));
        } else {
            if (previous.player.moving()) {
                broadcastExcept(participant, moved(player));
            }
            if (!previous.player.avatarId().equals(saved.avatarId()) || !previous.player.equipment().equals(saved.equipment())) {
                broadcastExcept(participant, equipmentChanged(player));
            }
        }
    }

    @EventListener
    synchronized void equipmentSaved(AvatarEquipmentSaved event) {
        Participant participant = players.get(event.playerId());
        if (participant == null) {
            return;
        }
        if (participant.deadline != null && !clock.instant().isBefore(participant.deadline)) {
            remove(participant, true);
            return;
        }
        // 저장 이벤트가 서로 다른 순서로 도착해도 커밋된 최신 코디를 반영한다.
        participant.player = participant.player.withAppearance(equipment.getAppearance(event.playerId()));
        broadcastExcept(null, equipmentChanged(participant.player));
    }

    @Override
    protected synchronized void handleTextMessage(WebSocketSession socket, TextMessage message) {
        HarborConnection connection = connection(socket);
        if (connection == null) {
            return;
        }
        Participant participant = current(connection);
        if (participant == null || participant.deadline != null || connection.isClosing() || !socket.isOpen()) {
            return;
        }
        EndReason reason = connection.login.endReason();
        if (reason != null) {
            endLogin(connection, reason);
            return;
        }
        try {
            JsonNode request = json.readTree(message.getPayload());
            require(request != null && request.isObject() && request.path("type").isString());
            JsonNode payload = request.path("payload");
            require(payload.isObject());
            switch (request.path("type").asString()) {
                case "MOVE" -> move(participant, payload);
                case "WAVE" -> {
                    require(payload.isEmpty());
                    wave(participant);
                }
                case "CHAT_SEND" -> chat(participant, payload);
                case "LEAVE" -> {
                    require(payload.isEmpty());
                    remove(participant, true);
                    connection.finish(null, CloseStatus.NORMAL);
                }
                default -> invalidMessage(connection);
            }
        } catch (JacksonException | IllegalArgumentException ex) {
            invalidMessage(connection);
        }
    }

    private void move(Participant participant, JsonNode payload) {
        JsonNode xNode = payload.path("x");
        JsonNode yNode = payload.path("y");
        JsonNode directionNode = payload.path("direction");
        JsonNode movingNode = payload.path("moving");
        JsonNode sequenceNode = payload.path("seq");
        require(xNode.isNumber() && yNode.isNumber() && directionNode.isString() && movingNode.isBoolean()
                && sequenceNode.isIntegralNumber() && sequenceNode.canConvertToLong());
        double x = xNode.asDouble();
        double y = yNode.asDouble();
        Direction direction = Direction.valueOf(directionNode.asString());
        boolean moving = movingNode.asBoolean();
        long sequence = sequenceNode.asLong();
        require(Double.isFinite(x) && Double.isFinite(y) && sequence >= 0 && sequence <= MAX_SEQUENCE);
        if (!participant.budget.advanceSequence(sequence)) {
            return;
        }
        HarborPlayer player = participant.player;
        double distance = map.travelDistance(player.x(), player.y(), x, y);
        if (!participant.budget.allow(distance, clock.instant())) {
            participant.connection.send(event("POSITION_CORRECTED", Map.of(
                    "x", player.x(), "y", player.y(), "direction", player.direction(),
                    "moving", player.moving(), "seq", sequence)));
            return;
        }
        participant.player = player.at(x, y, direction, moving);
        broadcastExcept(participant, moved(participant.player));
    }

    private void wave(Participant sender) {
        TextMessage wave = event("WAVE", Map.of("playerId", sender.player.playerId()));
        for (Participant participant : players.values()) {
            if (participant.deadline == null && sender.player.within(participant.player, NEARBY_RADIUS)) {
                participant.connection.send(wave);
            }
        }
    }

    private void chat(Participant sender, JsonNode payload) {
        HarborConnection connection = sender.connection;
        String requestId = chatRequestId(payload.path("requestId"));
        JsonNode channelNode = payload.path("channel");
        JsonNode bodyNode = payload.path("body");
        if (requestId == null || !channelNode.isString() || !bodyNode.isString()) {
            invalidChatMessage(connection, requestId, "채팅 메시지 형식을 확인해 주세요.");
            return;
        }

        ChatChannel channel;
        try {
            channel = ChatChannel.valueOf(channelNode.asString());
        } catch (IllegalArgumentException ex) {
            invalidChatMessage(connection, requestId, "채팅 모드를 확인해 주세요.");
            return;
        }
        String rawBody = bodyNode.asString();
        String body = stripChatWhitespace(rawBody);
        if (body.isEmpty() || body.codePointCount(0, body.length()) > MAX_CHAT_BODY_LENGTH
                || !isSingleLineText(rawBody)) {
            invalidChatMessage(connection, requestId, "채팅은 줄바꿈 없이 1~200자로 작성해 주세요.");
            return;
        }

        Instant now = clock.instant();
        long retryAfterMs = chatRateLimiter.accept(connection.principal.playerId(), now);
        if (retryAfterMs > 0) {
            connection.send(event("ERROR", Map.of(
                    "code", "CHAT_RATE_LIMITED", "message", "채팅이 너무 빨라요. 잠시 뒤 다시 보내 주세요.",
                    "requestId", requestId, "retryAfterMs", retryAfterMs)));
            return;
        }

        Map<String, Object> message = Map.of("playerId", connection.principal.getName(),
                "displayName", connection.principal.displayName(), "channel", channel.name(),
                "body", body, "sentAt", now.toString());
        var echo = new LinkedHashMap<>(message);
        echo.put("requestId", requestId);
        connection.send(event("CHAT_MESSAGE", echo));

        TextMessage chatMessage = event("CHAT_MESSAGE", message);
        for (Participant recipient : players.values()) {
            if (recipient != sender && recipient.deadline == null && !recipient.connection.isClosing()
                    && recipient.connection.socket.isOpen() && recipient.connection.login.endReason() == null
                    && (channel == ChatChannel.GLOBAL || sender.player.within(recipient.player, NEARBY_RADIUS))) {
                recipient.connection.send(chatMessage);
            }
        }
    }

    private static String chatRequestId(JsonNode node) {
        if (!node.isString()) {
            return null;
        }
        String value = node.asString();
        return value.codePointCount(0, value.length()) <= MAX_REQUEST_ID_LENGTH
                && isSingleLineText(value) && !stripChatWhitespace(value).isEmpty() ? value : null;
    }

    private static boolean isSingleLineText(String value) {
        return value.codePoints().noneMatch(cp -> Character.isISOControl(cp) || cp == 0x2028 || cp == 0x2029
                || (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE));
    }

    private static String stripChatWhitespace(String value) {
        int start = 0;
        int end = value.length();
        while (start < end) {
            int cp = value.codePointAt(start);
            if (!Character.isSpaceChar(cp) && cp != 0xfeff) {
                break;
            }
            start += Character.charCount(cp);
        }
        while (end > start) {
            int cp = value.codePointBefore(end);
            if (!Character.isSpaceChar(cp) && cp != 0xfeff) {
                break;
            }
            end -= Character.charCount(cp);
        }
        return value.substring(start, end);
    }

    private void invalidChatMessage(HarborConnection connection, String requestId, String message) {
        if (requestId == null) {
            invalidMessage(connection);
            return;
        }
        connection.send(event("ERROR", Map.of("code", "INVALID_MESSAGE", "message", message, "requestId", requestId)));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        HarborConnection connection = connection(socket);
        if (connection != null) {
            disconnected(connection);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession socket, Throwable exception) {
        HarborConnection connection = connection(socket);
        if (connection != null) {
            disconnected(connection);
        }
    }

    private synchronized void disconnected(HarborConnection connection) {
        if (connection.disconnected) {
            return;
        }
        connection.disconnected = true;
        connection.abort(CloseStatus.NORMAL);
        Participant participant = current(connection);
        if (participant == null) {
            retireConnection(connection);
            return;
        }
        if (connection.login.endReason() != null) {
            remove(participant, true);
            return;
        }
        participant.deadline = clock.instant().plus(GRACE);
        if (participant.player.moving()) {
            HarborPlayer player = participant.player;
            participant.player = player.at(player.x(), player.y(), player.direction(), false);
            broadcastExcept(participant, moved(participant.player));
        }
        participant.expiry = scheduler.schedule(() -> expireGrace(participant), participant.deadline);
    }

    private synchronized void expireGrace(Participant participant) {
        if (current(participant.connection) != participant || participant.deadline == null) {
            return;
        }
        if (clock.instant().isBefore(participant.deadline)) {
            participant.expiry = scheduler.schedule(() -> expireGrace(participant), participant.deadline);
            return;
        }
        remove(participant, true);
    }

    private void loginEnded(HarborConnection connection, EndReason reason) {
        synchronized (this) {
            if (connection.retired && !connection.loginEnding) {
                return;
            }
            if (!connection.loginEnding) {
                endLogin(connection, reason);
            }
        }
        connection.awaitFinish();
    }

    private void endLogin(HarborConnection connection, EndReason reason) {
        connection.loginEnding = true;
        Participant participant = current(connection);
        if (participant != null) {
            remove(participant, true);
        } else {
            retireConnection(connection);
        }
        TextMessage notice = reason == EndReason.EXPIRED ? event("SESSION_EXPIRED", Map.of()) : null;
        connection.finish(notice, CloseStatus.NORMAL);
    }

    private Participant current(HarborConnection connection) {
        Participant participant = players.get(connection.principal.playerId());
        return participant != null && participant.connection == connection ? participant : null;
    }

    private void remove(Participant participant, boolean announce) {
        players.remove(participant.connection.principal.playerId());
        if (participant.expiry != null) {
            participant.expiry.cancel(false);
        }
        retireConnection(participant.connection);
        if (announce) {
            broadcastExcept(participant, event("PLAYER_LEFT", Map.of("playerId", participant.player.playerId())));
        }
    }

    private void retireConnection(HarborConnection connection) {
        connection.retired = true;
        // 메시지 처리에서 먼저 만료를 감지한 경우에도 실제 로그인 종료가 알림 전송을 기다릴 수 있다.
        if (!connection.loginEnding || connection.disconnected) {
            connection.login.unsubscribe(connection.loginListener);
        }
    }

    private void broadcastExcept(Participant sender, TextMessage message) {
        for (Participant participant : players.values()) {
            if (participant != sender && participant.deadline == null) {
                participant.connection.send(message);
            }
        }
    }

    private TextMessage moved(HarborPlayer player) {
        return event("PLAYER_MOVED", Map.of("playerId", player.playerId(), "x", player.x(), "y", player.y(),
                "direction", player.direction(), "moving", player.moving()));
    }

    private TextMessage equipmentChanged(HarborPlayer player) {
        return event("EQUIPMENT_CHANGED", Map.of("playerId", player.playerId(), "avatarId", player.avatarId(), "equipment", player.equipment()));
    }

    private void invalidMessage(HarborConnection connection) {
        connection.send(event("ERROR", Map.of("code", "INVALID_MESSAGE", "message", "메시지 형식을 확인해 주세요.")));
    }

    private TextMessage event(String type, Object payload) {
        return new TextMessage(json.writeValueAsString(new Event(type, payload)));
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalArgumentException("잘못된 메시지입니다.");
        }
    }

    private static HarborConnection connection(WebSocketSession socket) {
        return socket.getAttributes().get(CONNECTION) instanceof HarborConnection connection ? connection : null;
    }

    @PreDestroy
    synchronized void shutdown() {
        for (Participant participant : List.copyOf(players.values())) {
            remove(participant, false);
            participant.connection.abort(CloseStatus.GOING_AWAY);
        }
        chatRateLimiter.clear();
    }

    private record Event(String type, Object payload) {}

    private static final class Participant {
        final HarborConnection connection;
        final MovementBudget budget;
        HarborPlayer player;
        Instant deadline;
        ScheduledFuture<?> expiry;

        Participant(HarborConnection connection, HarborPlayer player, MovementBudget budget) {
            this.connection = connection;
            this.player = player;
            this.budget = budget;
        }
    }
}
