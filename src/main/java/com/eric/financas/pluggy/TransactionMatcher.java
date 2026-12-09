package com.eric.financas.pluggy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Decide se uma transação do banco corresponde a um lançamento manual já existente.
 * <p>
 * O repositório já filtra conta, valor e sentido; aqui entra a data (o banco às vezes registra
 * em outro dia) e o desempate quando há mais de um candidato equivalente.
 */
public final class TransactionMatcher {

    public static final int TOLERANCE_DAYS = 2;

    private TransactionMatcher() {
    }

    public record Candidate(UUID id, LocalDate date, Instant createdAt) {
    }

    /** chosen é null quando nada casou; candidateCount > 1 indica ambiguidade. */
    public record Result(Candidate chosen, int candidateCount) {
        public boolean found() {
            return chosen != null;
        }

        public boolean ambiguous() {
            return candidateCount > 1;
        }
    }

    public static Result match(LocalDate bankDate, List<Candidate> candidates) {
        List<Candidate> inWindow = candidates.stream()
                .filter(c -> Math.abs(ChronoUnit.DAYS.between(c.date(), bankDate)) <= TOLERANCE_DAYS)
                .toList();
        if (inWindow.isEmpty()) {
            return new Result(null, 0);
        }
        Candidate best = inWindow.stream()
                .min(Comparator
                        .comparingLong((Candidate c) -> Math.abs(ChronoUnit.DAYS.between(c.date(), bankDate)))
                        .thenComparing(Candidate::createdAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Candidate::id))
                .orElseThrow();
        return new Result(best, inWindow.size());
    }
}
