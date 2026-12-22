package com.codyverse.server.auth.session;

import com.codyverse.server.global.exception.BusinessException;
import com.codyverse.server.global.exception.ErrorCode;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionBindingEvent;
import jakarta.servlet.http.HttpSessionBindingListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Consumer;

@Service
public class LoginSessions {

    private static final String KEY = LoginSessions.class.getName();
    private static final String VERIFIED_LOGIN = KEY + ".verifiedLogin";
    private static final Duration IDLE = Duration.ofHours(8);
    private static final Duration MAX_LIFETIME = Duration.ofHours(24);

    private final Clock clock;
    private final TaskScheduler scheduler;
    private final boolean secure;

    public LoginSessions(Clock clock, @Qualifier("sessionScheduler") TaskScheduler scheduler,
                         @Value("${server.servlet.session.cookie.secure}") boolean secure) {
        this.clock = clock;
        this.scheduler = scheduler;
        this.secure = secure;
    }

    public void start(HttpSession session) {
        Instant now = clock.instant();
        Lifetime lifetime = new Lifetime(now.plus(MAX_LIFETIME), now.plus(IDLE));
        synchronized (session) {
            // 컨테이너의 자동 정리보다 8시간 만료 알림이 먼저 실행되도록 여유를 둔다.
            session.setMaxInactiveInterval((int) IDLE.plusMinutes(1).toSeconds());
            session.setAttribute(KEY, lifetime);
            lifetime.schedule(session);
        }
    }

    public Instant expiresAt(HttpSession session) {
        return check(session, current(session), null);
    }

    public void verifyRequest(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        Lifetime login = current(session);
        check(session, login, null);
        request.setAttribute(VERIFIED_LOGIN, login);
    }

    public enum EndReason { EXPIRED, SIGNED_OUT }

    // 핸드셰이크 이후에도 검증 당시의 로그인에만 연결을 등록한다.
    public interface Login {
        void subscribe(Consumer<EndReason> listener);
        void unsubscribe(Consumer<EndReason> listener);
        EndReason endReason();
    }

    public Login verifiedLogin(HttpServletRequest request) {
        if (!(request.getAttribute(VERIFIED_LOGIN) instanceof Lifetime login)) {
            throw new BusinessException(ErrorCode.SESSION_REQUIRED);
        }
        check(request.getSession(false), login, null);
        return login;
    }

    public Instant recordActivity(HttpServletRequest request, HttpServletResponse response) {
        if (!(request.getAttribute(VERIFIED_LOGIN) instanceof Lifetime login)) {
            throw new BusinessException(ErrorCode.SESSION_REQUIRED);
        }
        return check(request.getSession(false), login, response);
    }

    // 이전 로그인에서 대기하던 요청은 교체된 세션 정보를 갱신할 수 없다.
    private Instant check(HttpSession session, Lifetime lifetime, HttpServletResponse renewal) {
        if (session == null || lifetime == null) {
            throw new BusinessException(ErrorCode.SESSION_REQUIRED);
        }
        synchronized (session) {
            if (current(session) != lifetime) {
                throw new BusinessException(ErrorCode.SESSION_REQUIRED);
            }
            Instant now = clock.instant();
            if (!now.isBefore(lifetime.expiresAt)) {
                invalidate(session);
                throw new BusinessException(ErrorCode.SESSION_REQUIRED);
            }
            if (renewal != null) {
                Instant next = now.plus(IDLE);
                Instant deadline = next.isBefore(lifetime.limit) ? next : lifetime.limit;
                long seconds = Duration.between(now, deadline).toSeconds();
                if (seconds > 0) {
                    refreshCookie(session, renewal, (int) seconds);
                    lifetime.expiresAt = deadline;
                }
            }
            return lifetime.expiresAt;
        }
    }

    private Lifetime current(HttpSession session) {
        try {
            return session != null && session.getAttribute(KEY) instanceof Lifetime lifetime ? lifetime : null;
        } catch (IllegalStateException ignored) {
            // 서블릿 컨테이너가 이미 무효화한 세션이다.
            return null;
        }
    }

    public void invalidate(HttpSession session) {
        if (session == null) {
            return;
        }
        synchronized (session) {
            Lifetime login = current(session);
            if (login != null) {
                // 컨테이너가 HTTP 세션과 함께 소켓을 닫기 전에 만료를 알린다.
                login.end();
            }
            try {
                session.invalidate();
            } catch (IllegalStateException ignored) {
                // 만료와 로그아웃이 겹쳐 이미 종료된 경우다.
            }
        }
    }

    private void refreshCookie(HttpSession session, HttpServletResponse response, int seconds) {
        Cookie cookie = new Cookie("JSESSIONID", session.getId());
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        cookie.setSecure(secure);
        cookie.setAttribute("SameSite", "Lax");
        cookie.setMaxAge(seconds);
        response.addCookie(cookie);
    }

    private final class Lifetime implements HttpSessionBindingListener, Login {
        private final Instant limit;
        private volatile Instant expiresAt;
        private final Set<Consumer<EndReason>> listeners = new HashSet<>();
        private EndReason ended;
        private volatile ScheduledFuture<?> task;
        private volatile boolean unbound;

        Lifetime(Instant limit, Instant expiresAt) {
            this.limit = limit;
            this.expiresAt = expiresAt;
        }

        @Override
        public void subscribe(Consumer<EndReason> listener) {
            EndReason reason;
            synchronized (listeners) {
                reason = ended;
                if (reason == null && clock.instant().isBefore(expiresAt)) {
                    listeners.add(listener);
                    return;
                }
            }
            listener.accept(reason == null ? EndReason.EXPIRED : reason);
        }

        @Override
        public void unsubscribe(Consumer<EndReason> listener) {
            synchronized (listeners) {
                listeners.remove(listener);
            }
        }

        @Override
        public EndReason endReason() {
            synchronized (listeners) {
                if (ended != null) {
                    return ended;
                }
                return clock.instant().isBefore(expiresAt) ? null : EndReason.EXPIRED;
            }
        }

        void end() {
            Set<Consumer<EndReason>> pending;
            synchronized (listeners) {
                if (ended != null) {
                    return;
                }
                ended = clock.instant().isBefore(expiresAt) ? EndReason.SIGNED_OUT : EndReason.EXPIRED;
                pending = Set.copyOf(listeners);
                listeners.clear();
            }
            pending.forEach(listener -> listener.accept(ended));
        }

        // 매 입력마다 예약을 교체하지 않고 이전 만료 시각에 최신 기한을 확인한다.
        void schedule(HttpSession session) {
            task = scheduler.schedule(() -> expire(session), expiresAt);
            if (unbound) {
                task.cancel(false);
            }
        }

        private void expire(HttpSession session) {
            synchronized (session) {
                if (current(session) != this) {
                    return;
                }
                if (clock.instant().isBefore(expiresAt)) {
                    schedule(session);
                } else {
                    invalidate(session);
                }
            }
        }

        @Override
        public void valueUnbound(HttpSessionBindingEvent event) {
            unbound = true;
            end();
            if (task != null) {
                task.cancel(false);
            }
        }
    }
}
