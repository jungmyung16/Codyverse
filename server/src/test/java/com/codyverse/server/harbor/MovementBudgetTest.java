package com.codyverse.server.harbor;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class MovementBudgetTest {

    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void capsAccumulatedMovementAndDoesNotReuseSpentTime() {
        var budget = new MovementBudget(START);
        assertThat(budget.allow(8, START.plusMillis(100))).isTrue();
        assertThat(budget.allow(1, START.plusMillis(100))).isFalse();
        assertThat(budget.allow(25, START.plusSeconds(10))).isFalse();
        assertThat(budget.allow(24, START.plusSeconds(10))).isTrue();
        assertThat(budget.allow(1, START.plusSeconds(10))).isFalse();
        assertThat(budget.allow(0, START.plusSeconds(10))).isTrue();
        assertThat(budget.allow(Double.POSITIVE_INFINITY, START.plusSeconds(11))).isFalse();
    }

    @Test
    void ignoresRepeatedAndOutOfOrderSequences() {
        var budget = new MovementBudget(START);
        assertThat(budget.advanceSequence(0)).isTrue();
        assertThat(budget.advanceSequence(2)).isTrue();
        assertThat(budget.advanceSequence(1)).isFalse();
        assertThat(budget.advanceSequence(2)).isFalse();
        assertThat(new MovementBudget(START).advanceSequence(0)).isTrue();
    }
}
