package com.codyverse.server.chat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** 항구 상태 잠금 아래에서 사용자별 허용 시각을 관리한다. */
public final class ChatRateLimiter {

    private static final Duration WINDOW = Duration.ofSeconds(10);
    private static final Duration MIN_INTERVAL = Duration.ofSeconds(1);
    private static final int MAX_MESSAGES = 5;

    private final Map<Long, Deque<Instant>> accepted = new HashMap<>();
    private Instant lastObserved;

    /** 허용하면 0을, 제한하면 재시도까지 남은 밀리초를 반환한다. */
    public long accept(long playerId, Instant now) {
        if (lastObserved != null && now.isBefore(lastObserved)) {
            now = lastObserved;
        }
        lastObserved = now;
        Instant cutoff = now.minus(WINDOW);
        accepted.values().removeIf(times -> {
            while (!times.isEmpty() && !times.getFirst().isAfter(cutoff)) {
                times.removeFirst();
            }
            return times.isEmpty();
        });

        Deque<Instant> times = accepted.computeIfAbsent(playerId, ignored -> new ArrayDeque<>());
        Instant retryAt = now;
        if (!times.isEmpty()) {
            Instant earliest = times.getLast().plus(MIN_INTERVAL);
            if (earliest.isAfter(retryAt)) {
                retryAt = earliest;
            }
        }
        if (times.size() >= MAX_MESSAGES) {
            Instant earliest = times.getFirst().plus(WINDOW);
            if (earliest.isAfter(retryAt)) {
                retryAt = earliest;
            }
        }
        if (retryAt.isAfter(now)) {
            return Math.ceilDiv(Duration.between(now, retryAt).toNanos(), 1_000_000L);
        }
        times.addLast(now);
        return 0;
    }

    public void clear() {
        accepted.clear();
        lastObserved = null;
    }
}
