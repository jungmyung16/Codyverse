package com.codyverse.server.harbor;

import java.time.Duration;
import java.time.Instant;

public final class MovementBudget {

    private static final double SPEED = 80;
    private static final double MAX_DISTANCE = SPEED * 0.3;
    private static final double EPSILON = 1e-6;

    private long lastSequence = -1;
    private Instant updatedAt;
    private double available;

    public MovementBudget(Instant now) {
        updatedAt = now;
    }

    public boolean advanceSequence(long sequence) {
        if (sequence <= lastSequence) {
            return false;
        }
        lastSequence = sequence;
        return true;
    }

    public boolean allow(double distance, Instant now) {
        if (now.isAfter(updatedAt)) {
            Duration elapsed = Duration.between(updatedAt, now);
            double seconds = elapsed.getSeconds() + elapsed.getNano() / 1_000_000_000.0;
            available = Math.min(MAX_DISTANCE, available + SPEED * seconds);
            updatedAt = now;
        }
        if (!Double.isFinite(distance) || distance > available + EPSILON) {
            return false;
        }
        available = Math.max(0, available - distance);
        return true;
    }
}
