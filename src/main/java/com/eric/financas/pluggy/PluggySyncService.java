package com.eric.financas.pluggy;

import com.eric.financas.common.exception.BusinessException;
import com.eric.financas.pluggy.dto.PluggyItem;
import com.eric.financas.pluggy.dto.PluggyStatus;
import com.eric.financas.pluggy.dto.PluggyTransaction;
import com.eric.financas.pluggy.dto.SyncResult;
import com.eric.financas.transaction.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Orquestra uma sincronização: lê o status da conexão e as transações que a Pluggy já tem e entrega o lote
 * ao PluggyImportService.
 * <p>
 * É só leitura: o Meu Pluggy não aceita pedido de atualização por API (a conexão se atualiza sozinha, cerca de
 * uma vez por dia). Por isso transações de hoje podem só aparecer amanhã; a mensagem mostra a data dos dados.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PluggySyncService {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm");
    private static final int OVERLAP_DAYS = 7;

    private static final Set<String> RUNNING = Set.of("UPDATING", "CREATED");
    private static final Set<String> NEEDS_USER = Set.of(
            "LOGIN_ERROR", "WAITING_USER_INPUT", "WAITING_USER_ACTION", "INVALID_CREDENTIALS");

    private final PluggyProperties props;
    private final PluggyClient client;
    private final PluggyImportService importer;
    private final PluggySyncStateRepository states;
    private final TransactionRepository transactions;

    private final ReentrantLock lock = new ReentrantLock();

    public PluggyStatus status(UUID userId) {
        PluggySyncState s = states.findById(userId).orElse(null);
        return new PluggyStatus(true,
                s != null ? s.getLastRunAt() : null,
                s != null ? s.getLastSuccessAt() : null,
                s != null ? s.getLastStatus() : null,
                s != null ? s.getLastMessage() : null,
                transactions.countByUserIdAndNeedsReviewTrueAndDeletedAtIsNull(userId));
    }

    public SyncResult sync(UUID userId) {
        if (!props.enabled()) {
            throw new BusinessException("A integração com a Pluggy está desativada (PLUGGY_ENABLED)");
        }
        if (!lock.tryLock()) {
            throw new BusinessException("Já existe uma sincronização em andamento");
        }
        try {
            return doSync(userId);
        } finally {
            lock.unlock();
        }
    }

    private SyncResult doSync(UUID userId) {
        Instant now = Instant.now();
        PluggySyncState state = states.findById(userId).orElseGet(() -> new PluggySyncState(userId));
        List<String> notes = new ArrayList<>();

        try {
            PluggyItem item = client.fetchItem();
            String itemStatus = item.status();
            if (itemStatus != null && NEEDS_USER.contains(itemStatus.toUpperCase())) {
                throw new BusinessException("O banco pediu uma ação sua (status " + itemStatus
                        + "). Reconecte a conta em meu.pluggy.ai e confira se o PLUGGY_ITEM_ID continua o mesmo.");
            }
            if (itemStatus != null && RUNNING.contains(itemStatus.toUpperCase())) {
                notes.add("O banco está atualizando agora; o que chegar depois entra na próxima sincronização.");
            }
            String freshness = freshness(item.lastUpdatedAt());
            if (freshness != null) {
                notes.add(freshness);
            }

            List<PluggyTransaction> raw = client.fetchTransactions(dateFrom(state));
            List<BankTransaction> batch = new ArrayList<>();
            for (PluggyTransaction r : raw) {
                try {
                    PluggyNormalizer.normalize(r, ZONE).ifPresent(batch::add);
                } catch (IllegalArgumentException e) {
                    log.warn("Pluggy: transação ignorada por dado inválido ({})", e.getMessage());
                }
            }

            PluggyImportService.Outcome out = importer.importBatch(userId, batch);
            int skipped = Math.max(raw.size() - out.created() - out.linked() - out.transfers(), 0);

            String message = summary(out) + (notes.isEmpty() ? "" : " " + String.join(" ", notes));
            state.success(now, message);
            states.save(state);

            return new SyncResult(itemStatus, raw.size(), out.created(), out.linked(), out.transfers(), skipped,
                    transactions.countByUserIdAndNeedsReviewTrueAndDeletedAtIsNull(userId), message);

        } catch (BusinessException e) {
            fail(state, now, e.getMessage());
            throw e;
        } catch (PluggyException e) {
            String msg = friendly(e);
            fail(state, now, msg);
            throw new BusinessException(msg);
        } catch (RuntimeException e) {
            log.error("Falha inesperada na sincronização com a Pluggy", e);
            String msg = "Erro inesperado ao sincronizar (veja os logs do servidor)";
            fail(state, now, msg);
            throw new BusinessException(msg);
        }
    }

    /** Desde a última sincronização com sucesso (com folga de alguns dias) ou, na primeira vez, desde a data de corte. */
    private Instant dateFrom(PluggySyncState state) {
        LocalDate from = props.cutoff();
        if (state.getLastSuccessAt() != null) {
            LocalDate overlap = LocalDate.ofInstant(state.getLastSuccessAt(), ZONE).minusDays(OVERLAP_DAYS);
            if (overlap.isAfter(from)) {
                from = overlap;
            }
        }
        // um dia a mais para trás: datas sem hora chegam como meia-noite UTC; o filtro exato é feito na importação
        return from.minusDays(1).atStartOfDay(ZONE).toInstant();
    }

    /** "Dados do banco de 01/12 às 23:12." (quando a Pluggy buscou no banco pela última vez). */
    private static String freshness(String lastUpdatedAt) {
        if (lastUpdatedAt == null || lastUpdatedAt.isBlank()) {
            return null;
        }
        try {
            return "Dados do banco de " + WHEN.format(Instant.parse(lastUpdatedAt).atZone(ZONE)) + ".";
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private void fail(PluggySyncState state, Instant now, String message) {
        state.failure(now, message);
        states.save(state);
    }

    private static String summary(PluggyImportService.Outcome out) {
        if (out.created() + out.linked() + out.transfers() == 0) {
            return "Nada novo para importar.";
        }
        return out.created() + " novo(s), " + out.linked() + " ligado(s) a lançamentos manuais, "
                + out.transfers() + " transferência(s).";
    }

    private static String friendly(PluggyException e) {
        return switch (e.status()) {
            case 0 -> e.getMessage() + ". Tente de novo mais tarde.";
            case 401, 403 -> "A Pluggy recusou as credenciais (HTTP " + e.status()
                    + "). Confira PLUGGY_CLIENT_ID e PLUGGY_CLIENT_SECRET.";
            case 404 -> "A Pluggy não encontrou o item ou a conta (HTTP 404). Confira PLUGGY_ITEM_ID e PLUGGY_ACCOUNT_ID.";
            case 429 -> "Limite de chamadas da Pluggy atingido (HTTP 429). Tente de novo mais tarde.";
            default -> e.getMessage() + ".";
        };
    }
}
