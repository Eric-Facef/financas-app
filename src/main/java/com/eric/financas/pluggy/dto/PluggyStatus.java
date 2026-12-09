package com.eric.financas.pluggy.dto;

import java.time.Instant;

/** O que a tela precisa saber para mostrar (ou esconder) o card de sincronização. */
public record PluggyStatus(
        boolean available,
        Instant lastRunAt,
        Instant lastSuccessAt,
        String lastStatus,
        String lastMessage,
        long pendingReview
) {

    public static PluggyStatus unavailable() {
        return new PluggyStatus(false, null, null, null, null, 0);
    }
}
