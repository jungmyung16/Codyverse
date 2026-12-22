package com.codyverse.server.realtime;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.auth.session.LoginSessions.EndReason;
import com.codyverse.server.auth.session.LoginSessions.Login;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.adapter.NativeWebSocketSession;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class HarborConnection {

    private static final Logger log = LoggerFactory.getLogger(HarborConnection.class);
    private static final int MAX_PENDING = 128;
    private static final long SEND_TIMEOUT_MS = 2000;

    final WebSocketSession socket;
    final CodyversePrincipal principal;
    final Login login;
    final Consumer<EndReason> loginListener;

    // 항구 핸들러의 상태 잠금 아래에서만 읽고 쓴다.
    boolean disconnected;
    boolean retired;
    boolean loginEnding;

    private final ArrayBlockingQueue<Outbound> pending = new ArrayBlockingQueue<>(MAX_PENDING + 1);
    private final CompletableFuture<Void> finished = new CompletableFuture<>();
    private boolean closing;

    HarborConnection(WebSocketSession socket, CodyversePrincipal principal, Login login,
                     BiConsumer<HarborConnection, EndReason> onLoginEnd) {
        this.socket = socket;
        this.principal = principal;
        this.login = login;
        this.loginListener = reason -> onLoginEnd.accept(this, reason);
    }

    void start(Consumer<HarborConnection> onClosed) {
        socket.setTextMessageSizeLimit(4096);
        if (socket instanceof NativeWebSocketSession adapter) {
            var nativeSession = adapter.getNativeSession(jakarta.websocket.Session.class);
            if (nativeSession != null) {
                nativeSession.getUserProperties().put("org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT", SEND_TIMEOUT_MS);
            }
        }
        Thread.ofVirtual().name("harbor-send-" + socket.getId()).start(() -> writeMessages(onClosed));
    }

    synchronized boolean isClosing() {
        return closing;
    }

    synchronized void send(TextMessage message) {
        if (closing) {
            return;
        }
        if (pending.size() >= MAX_PENDING) {
            abort(CloseStatus.SESSION_NOT_RELIABLE);
            return;
        }
        pending.add(new Outbound(message, null));
    }

    synchronized void finish(TextMessage message, CloseStatus status) {
        if (!closing) {
            closing = true;
            // 종료되는 연결에 쌓인 게임 이벤트보다 종료 알림을 우선 처리한다.
            pending.clear();
            pending.add(new Outbound(message, status));
        }
    }

    synchronized void abort(CloseStatus status) {
        closing = true;
        pending.clear();
        pending.add(new Outbound(null, status));
    }

    // 인증 세션이 컨테이너에서 무효화되기 전에 종료 알림 전송을 기다린다.
    void awaitFinish() {
        try {
            finished.get(SEND_TIMEOUT_MS + 500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
            log.debug("WebSocket 종료 전송 대기 시간이 초과되었습니다. id={}", socket.getId());
        }
    }

    private void writeMessages(Consumer<HarborConnection> onClosed) {
        CloseStatus status = CloseStatus.NORMAL;
        try {
            while (socket.isOpen()) {
                Outbound next = pending.take();
                if (next.message != null) {
                    socket.sendMessage(next.message);
                }
                if (next.status != null) {
                    status = next.status;
                    break;
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ex) {
            status = CloseStatus.SESSION_NOT_RELIABLE;
            log.debug("WebSocket 전송에 실패했습니다. id={}", socket.getId());
        } finally {
            try {
                if (socket.isOpen()) {
                    socket.close(status);
                }
            } catch (IOException | RuntimeException ex) {
                log.debug("WebSocket을 닫지 못했습니다. id={}", socket.getId());
            } finally {
                finished.complete(null);
                onClosed.accept(this);
            }
        }
    }

    private record Outbound(TextMessage message, CloseStatus status) {}
}
