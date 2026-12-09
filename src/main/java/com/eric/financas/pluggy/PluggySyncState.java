package com.eric.financas.pluggy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Estado da última sincronização. As colunas last_refresh_at, refresh_day e refreshes_today da V5 ficaram sem
 * uso (o Meu Pluggy não aceita pedido de atualização por API); não foram removidas para não alterar a migration.
 */
@Entity
@Table(name = "pluggy_sync_state")
@Getter
@NoArgsConstructor
public class PluggySyncState {

    private static final int MAX_MESSAGE = 300;

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    /** OK ou ERRO. */
    @Column(name = "last_status", length = 10)
    private String lastStatus;

    @Column(name = "last_message", length = MAX_MESSAGE)
    private String lastMessage;

    public PluggySyncState(UUID userId) {
        this.userId = userId;
    }

    public void success(Instant now, String message) {
        lastRunAt = now;
        lastSuccessAt = now;
        lastStatus = "OK";
        lastMessage = truncate(message);
    }

    public void failure(Instant now, String message) {
        lastRunAt = now;
        lastStatus = "ERRO";
        lastMessage = truncate(message);
    }

    private static String truncate(String s) {
        if (s == null) return null;
        return s.length() > MAX_MESSAGE ? s.substring(0, MAX_MESSAGE) : s;
    }
}
