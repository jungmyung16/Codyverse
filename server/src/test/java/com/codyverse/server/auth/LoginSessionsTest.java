package com.codyverse.server.auth;

import com.codyverse.server.auth.session.LoginSessions;
import com.codyverse.server.global.exception.BusinessException;
import com.codyverse.server.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.scheduling.TaskScheduler;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LoginSessionsTest {

    private final Clock clock = mock(Clock.class);
    private final TaskScheduler scheduler = mock(TaskScheduler.class);
    private final LoginSessions sessions = new LoginSessions(clock, scheduler, false);
    private final MockHttpSession session = new MockHttpSession();
    private final Instant start = Instant.parse("2026-12-01T00:00:00Z");

    private MockHttpServletRequest verifiedRequest(MockHttpSession source) {
        var request = new MockHttpServletRequest();
        request.setSession(source);
        sessions.verifyRequest(request);
        return request;
    }

    @Test
    void activityWithoutVerifiedLoginCannotRenewSession() {
        when(clock.instant()).thenReturn(start);
        sessions.start(session);
        var request = new MockHttpServletRequest();
        request.setSession(session);
        var response = new MockHttpServletResponse();
        when(clock.instant()).thenReturn(start.plusSeconds(60));
        var failure = assertThrows(BusinessException.class, () -> sessions.recordActivity(request, response));
        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.SESSION_REQUIRED);
        assertThat(response.getCookies()).isEmpty();
        assertThat(sessions.expiresAt(session)).isEqualTo(start.plus(8, ChronoUnit.HOURS));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void staleActivityCannotRenewAfterLogoutOrNewLogin(boolean loginAgain) throws Exception {
        var shared = spy(new MockHttpSession());
        var response = new MockHttpServletResponse();
        when(clock.instant()).thenReturn(start);
        sessions.start(shared);
        var read = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        doAnswer(call -> {
            Object value = call.callRealMethod();
            read.countDown();
            assertThat(resume.await(5, TimeUnit.SECONDS)).isTrue();
            return value;
        }).doCallRealMethod().when(shared).getAttribute(anyString());

        try (var executor = Executors.newSingleThreadExecutor()) {
            var pending = executor.submit(() -> assertThrows(BusinessException.class,
                    () -> sessions.recordActivity(verifiedRequest(shared), response)));
            try {
                assertThat(read.await(5, TimeUnit.SECONDS)).isTrue();
                if (loginAgain) {
                    sessions.start(shared);
                } else {
                    sessions.invalidate(shared);
                }
            } finally {
                resume.countDown();
            }
            assertThat(pending.get(5, TimeUnit.SECONDS).getErrorCode()).isEqualTo(ErrorCode.SESSION_REQUIRED);
            assertThat(response.getCookies()).isEmpty();
            if (loginAgain) {
                assertThat(sessions.expiresAt(shared)).isEqualTo(start.plus(8, ChronoUnit.HOURS));
            }
        }
    }

    @Test
    void cookieWriteFailureDoesNotExtendSessionOrBecomeAuthenticationError() {
        when(clock.instant()).thenReturn(start);
        sessions.start(session);
        when(clock.instant()).thenReturn(start.plusSeconds(3600));
        var response = mock(MockHttpServletResponse.class);
        doThrow(new IllegalStateException("committed")).when(response).addCookie(any());
        assertThatThrownBy(() -> sessions.recordActivity(verifiedRequest(session), response))
                .isInstanceOf(IllegalStateException.class).hasMessage("committed");
        assertThat(sessions.expiresAt(session)).isEqualTo(start.plus(8, ChronoUnit.HOURS));
    }

    @Test
    void timerRechecksActivityAndInvalidatesWithoutAnotherRequest() {
        var timer = ArgumentCaptor.forClass(Runnable.class);
        when(clock.instant()).thenReturn(start);
        sessions.start(session);
        verify(scheduler).schedule(timer.capture(), eq(start.plus(8, ChronoUnit.HOURS)));

        when(clock.instant()).thenReturn(start.plusSeconds(3600));
        var response = new MockHttpServletResponse();
        sessions.recordActivity(verifiedRequest(session), response);
        assertThat(response.getCookie("JSESSIONID").getSecure()).isFalse();

        when(clock.instant()).thenReturn(start.plus(8, ChronoUnit.HOURS));
        timer.getValue().run();
        assertThat(session.isInvalid()).isFalse();
        verify(scheduler).schedule(timer.capture(), eq(start.plus(9, ChronoUnit.HOURS)));

        when(clock.instant()).thenReturn(start.plus(9, ChronoUnit.HOURS));
        timer.getValue().run();
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void logoutCancelsPendingExpiry() {
        var task = mock(ScheduledFuture.class);
        doReturn(task).when(scheduler).schedule(any(Runnable.class), any(Instant.class));
        when(clock.instant()).thenReturn(start);
        sessions.start(session);
        session.invalidate();
        verify(task).cancel(false);
    }
}
