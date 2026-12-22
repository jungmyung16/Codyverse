package com.codyverse.server.chat;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ChatRateLimiterTest {

    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void enforcesBothBoundariesAndRoundsRetryTimeUp() {
        var limiter = new ChatRateLimiter();
        assertThat(limiter.accept(42, START)).isZero();
        assertThat(limiter.accept(42, START.plusMillis(999).plusNanos(1))).isEqualTo(1);
        for (int second = 1; second <= 4; second++) {
            assertThat(limiter.accept(42, START.plusSeconds(second))).isZero();
        }
        assertThat(limiter.accept(42, START.plusSeconds(5))).isEqualTo(5000);
        assertThat(limiter.accept(42, START.plusMillis(9999))).isEqualTo(1);
        assertThat(limiter.accept(42, START.plusSeconds(10))).isZero();
        assertThat(limiter.accept(42, START.plusMillis(10999))).isEqualTo(1);
        assertThat(limiter.accept(42, START.plusSeconds(11))).isZero();
    }

    @Test
    void keepsUsersIndependentAndRemovesExpiredRecords() {
        var limiter = new ChatRateLimiter();
        for (int second = 0; second < 5; second++) {
            assertThat(limiter.accept(42, START.plusSeconds(second))).isZero();
        }
        assertThat(limiter.accept(42, START.plusSeconds(5))).isEqualTo(5000);
        assertThat(limiter.accept(43, START.plusSeconds(5))).isZero();
        assertThat(limiter.accept(42, START.plusSeconds(20))).isZero();
        assertThat(limiter.accept(43, START.plusSeconds(20))).isZero();
        limiter.clear();
        assertThat(limiter.accept(42, START)).isZero();
    }

    @Test
    void doesNotAllowExtraMessagesWhenTheClockMovesBackwards() {
        var limiter = new ChatRateLimiter();
        assertThat(limiter.accept(42, START)).isZero();
        assertThat(limiter.accept(42, START.minusSeconds(1))).isEqualTo(1000);
        assertThat(limiter.accept(42, START.plusSeconds(1))).isZero();
    }
}
