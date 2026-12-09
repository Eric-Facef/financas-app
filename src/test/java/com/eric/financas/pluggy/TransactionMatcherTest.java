package com.eric.financas.pluggy;

import com.eric.financas.pluggy.TransactionMatcher.Candidate;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransactionMatcherTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

    private static Candidate cand(LocalDate date, String createdAt) {
        return new Candidate(UUID.randomUUID(), date, createdAt == null ? null : Instant.parse(createdAt));
    }

    @Test
    void noCandidatesMeansNoMatch() {
        assertFalse(TransactionMatcher.match(DAY, List.of()).found());
    }

    @Test
    void singleCandidateMatchesAndIsNotAmbiguous() {
        var c = cand(DAY, "2026-12-01T12:00:00Z");
        var r = TransactionMatcher.match(DAY, List.of(c));
        assertEquals(c.id(), r.chosen().id());
        assertFalse(r.ambiguous());
    }

    @Test
    void toleranceIsTwoDaysEitherWay() {
        assertTrue(TransactionMatcher.match(DAY, List.of(cand(DAY.minusDays(2), null))).found());
        assertTrue(TransactionMatcher.match(DAY, List.of(cand(DAY.plusDays(2), null))).found());
        assertFalse(TransactionMatcher.match(DAY, List.of(cand(DAY.minusDays(3), null))).found());
    }

    @Test
    void picksClosestDateAndFlagsAmbiguity() {
        var near = cand(DAY, "2026-12-01T12:00:00Z");
        var far = cand(DAY.minusDays(1), "2026-11-30T12:00:00Z");
        var outside = cand(DAY.minusDays(3), "2026-11-28T12:00:00Z");

        var r = TransactionMatcher.match(DAY, List.of(far, near, outside));

        assertEquals(near.id(), r.chosen().id());
        assertEquals(2, r.candidateCount());   // o de 3 dias fora da janela não conta
        assertTrue(r.ambiguous());
    }

    @Test
    void sameDateTieGoesToTheOldestEntry() {
        var newer = cand(DAY, "2026-12-01T09:00:00Z");
        var older = cand(DAY, "2026-12-01T08:00:00Z");
        assertEquals(older.id(), TransactionMatcher.match(DAY, List.of(newer, older)).chosen().id());
    }
}
