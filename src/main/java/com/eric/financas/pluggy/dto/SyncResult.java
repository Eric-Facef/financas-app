package com.eric.financas.pluggy.dto;

/** Resultado de uma sincronização, mostrado na tela. */
public record SyncResult(
        String itemStatus,
        int fetched,
        int created,
        int linked,
        int transfers,
        int skipped,
        long pendingReview,
        String message
) {
}
