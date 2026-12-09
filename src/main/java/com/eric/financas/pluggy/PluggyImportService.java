package com.eric.financas.pluggy;

import com.eric.financas.account.Account;
import com.eric.financas.account.AccountRepository;
import com.eric.financas.audit.AuditAction;
import com.eric.financas.audit.AuditService;
import com.eric.financas.category.Category;
import com.eric.financas.category.CategoryKind;
import com.eric.financas.category.CategoryRepository;
import com.eric.financas.common.exception.BusinessException;
import com.eric.financas.transaction.Transaction;
import com.eric.financas.transaction.TransactionRepository;
import com.eric.financas.transaction.TransactionSource;
import com.eric.financas.transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Grava no banco do app o que veio do banco real. Tudo numa única transação (ou entra o lote inteiro
 * ou nada). Para cada transação do banco, nesta ordem:
 * <ol>
 *   <li>anterior à data de corte, ou já conhecida (mesmo id): ignora;</li>
 *   <li>parecida com um lançamento manual (mesma conta, valor, sentido, data ±2 dias): só liga os dois;</li>
 *   <li>Pix de/para o CPF configurado: vira transferência com a poupança;</li>
 *   <li>senão: cria o lançamento, marcado para revisão.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PluggyImportService {

    private final PluggyProperties props;
    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final AuditService audit;

    public record Outcome(int created, int linked, int transfers) {
    }

    @Transactional
    public Outcome importBatch(UUID userId, List<BankTransaction> batch) {
        if (batch.isEmpty()) {
            return new Outcome(0, 0, 0);
        }

        List<Account> userAccounts = accounts.findByUserIdOrderByNameAsc(userId);
        Account checking = findByName(userAccounts, props.checkingAccountName())
                .orElseThrow(() -> new BusinessException("Conta corrente \"" + props.checkingAccountName()
                        + "\" não encontrada no app. Ajuste PLUGGY_CHECKING_ACCOUNT_NAME para o nome exato da conta."));
        Account savings = findByName(userAccounts, props.savingsAccountName()).orElse(null);

        List<Category> expenseCategories = categories.findByUserIdAndKindOrderByNameAsc(userId, CategoryKind.EXPENSE);
        List<Category> incomeCategories = categories.findByUserIdAndKindOrderByNameAsc(userId, CategoryKind.INCOME);

        int created = 0, linked = 0, transfersCreated = 0;

        List<BankTransaction> ordered = batch.stream()
                .sorted(Comparator.comparing(BankTransaction::date).thenComparing(BankTransaction::id))
                .toList();

        for (BankTransaction tx : ordered) {
            if (tx.date().isBefore(props.cutoff())) {
                continue;
            }
            if (transactions.existsByUserIdAndExternalId(userId, tx.id())) {
                continue;
            }

            boolean toTransferCpf = !props.transferCpf().isEmpty() && props.transferCpf().equals(tx.counterpartDocument());

            // 1) já existe um lançamento manual equivalente? Só liga.
            List<Transaction> found = transactions.findMatchCandidates(userId, checking.getId(), tx.amount(),
                    tx.credit() ? List.of(TransactionType.INCOME, TransactionType.TRANSFER_IN)
                            : List.of(TransactionType.EXPENSE, TransactionType.TRANSFER_OUT),
                    tx.date().minusDays(TransactionMatcher.TOLERANCE_DAYS),
                    tx.date().plusDays(TransactionMatcher.TOLERANCE_DAYS));
            var match = TransactionMatcher.match(tx.date(), found.stream()
                    .map(t -> new TransactionMatcher.Candidate(t.getId(), t.getOccurredOn(), t.getCreatedAt()))
                    .toList());
            if (match.found()) {
                Transaction manual = found.stream()
                        .filter(t -> t.getId().equals(match.chosen().id())).findFirst().orElseThrow();
                manual.setExternalId(tx.id());
                // Ligado entre vários equivalentes, ou Pix do CPF de transferência lançado como despesa/receita:
                // fica na lista de revisão para você conferir.
                if (match.ambiguous() || (toTransferCpf && manual.getTransferId() == null)) {
                    manual.setNeedsReview(true);
                }
                linked++;
                continue;
            }

            // 2) Pix de/para o CPF configurado: transferência entre a conta corrente e a poupança
            if (toTransferCpf && savings != null) {
                createTransfer(userId, checking, savings, tx);
                transfersCreated++;
                continue;
            }
            if (toTransferCpf) {
                log.warn("Poupança \"{}\" não encontrada no app: Pix do CPF de transferência importado como lançamento comum",
                        props.savingsAccountName());
            }

            // 3) lançamento novo, para revisão
            createRegular(userId, checking, tx, tx.credit() ? incomeCategories : expenseCategories);
            created++;
        }

        if (created + linked + transfersCreated > 0) {
            audit.record(userId, AuditAction.IMPORTACAO_PLUGGY, "Pluggy", "sync", Map.of(
                    "criados", String.valueOf(created),
                    "ligados", String.valueOf(linked),
                    "transferencias", String.valueOf(transfersCreated)));
        }
        return new Outcome(created, linked, transfersCreated);
    }

    private void createRegular(UUID userId, Account checking, BankTransaction tx, List<Category> kindCategories) {
        Transaction t = new Transaction();
        t.setUserId(userId);
        t.setAccount(checking);
        t.setCategory(pickCategory(kindCategories, PluggyCategoryMapper.suggestedName(tx),
                tx.credit() ? PluggyCategoryMapper.DEFAULT_INCOME : PluggyCategoryMapper.DEFAULT_EXPENSE));
        t.setType(tx.credit() ? TransactionType.INCOME : TransactionType.EXPENSE);
        t.setAmount(tx.amount());
        t.setDescription(tx.description());
        t.setOccurredOn(tx.date());
        t.setSource(TransactionSource.IMPORTED);
        t.setExternalId(tx.id());
        t.setNeedsReview(true);
        transactions.save(t);
    }

    /** Duas pernas ligadas por transfer_id, como no /transfers, mas sem checar saldo: o banco já aconteceu. */
    private void createTransfer(UUID userId, Account checking, Account savings, BankTransaction tx) {
        UUID transferId = UUID.randomUUID();
        Account from = tx.credit() ? savings : checking;
        Account to = tx.credit() ? checking : savings;
        String description = (tx.credit() ? "Pix de " : "Pix para ") + savings.getName();

        Transaction out = Transaction.transferLeg(userId, from, TransactionType.TRANSFER_OUT, tx.amount(),
                description, tx.date(), transferId);
        Transaction in = Transaction.transferLeg(userId, to, TransactionType.TRANSFER_IN, tx.amount(),
                description, tx.date(), transferId);
        out.setSource(TransactionSource.IMPORTED);
        in.setSource(TransactionSource.IMPORTED);
        // O id do banco fica na perna da conta corrente (a única que existe no extrato do banco)
        (tx.credit() ? in : out).setExternalId(tx.id());
        transactions.save(out);
        transactions.save(in);
    }

    private static Category pickCategory(List<Category> list, String wanted, String fallback) {
        return list.stream().filter(c -> c.getName().equalsIgnoreCase(wanted)).findFirst()
                .or(() -> list.stream().filter(c -> c.getName().equalsIgnoreCase(fallback)).findFirst())
                .or(() -> list.stream().findFirst())
                .orElse(null);
    }

    private static Optional<Account> findByName(List<Account> list, String name) {
        return list.stream().filter(a -> a.getName().equalsIgnoreCase(name)).findFirst();
    }
}
