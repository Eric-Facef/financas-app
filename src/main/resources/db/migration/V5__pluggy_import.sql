-- Integração com a Pluggy (Open Finance): lançamentos importados do banco.

ALTER TABLE transactions
    ADD COLUMN source       VARCHAR(10) NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL', 'IMPORTED')),
    ADD COLUMN external_id  VARCHAR(64),
    ADD COLUMN needs_review BOOLEAN     NOT NULL DEFAULT FALSE;

-- Um id do banco só pode estar ligado a um lançamento (evita importar duas vezes).
-- Inclui lançamentos excluídos de propósito: excluir um importado = "ignorar", não volta na próxima sincronização.
CREATE UNIQUE INDEX uq_tx_external ON transactions (user_id, external_id) WHERE external_id IS NOT NULL;

CREATE INDEX idx_tx_review ON transactions (user_id) WHERE needs_review AND deleted_at IS NULL;

-- Estado da última sincronização (um registro por usuário).
CREATE TABLE pluggy_sync_state (
    user_id          UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    last_run_at      TIMESTAMPTZ,
    last_success_at  TIMESTAMPTZ,
    last_status      VARCHAR(10),
    last_message     VARCHAR(300),
    last_refresh_at  TIMESTAMPTZ,
    refresh_day      DATE,
    refreshes_today  INTEGER NOT NULL DEFAULT 0
);
