package com.eric.financas.transaction;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.eric.financas.account.AccountType;

public interface TransactionRepository extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {

    Optional<Transaction> findByIdAndUserIdAndDeletedAtIsNull(UUID id, UUID userId);

    List<Transaction> findByTransferIdAndUserIdAndDeletedAtIsNull(UUID transferId, UUID userId);

    boolean existsByCategoryId(UUID categoryId);

    boolean existsByAccountId(UUID accountId);

    /** Evita N+1 ao montar a listagem (conta e categoria vêm no mesmo SELECT). */
    @Override
    @EntityGraph(attributePaths = {"account", "category"})
    Page<Transaction> findAll(Specification<Transaction> spec, Pageable pageable);

    /** Versão sem paginação (usada pelo extrato). */
    @Override
    @EntityGraph(attributePaths = {"account", "category"})
    List<Transaction> findAll(Specification<Transaction> spec, Sort sort);

    @EntityGraph(attributePaths = "account")
    List<Transaction> findByUserIdAndTransferIdInAndDeletedAtIsNull(UUID userId, Collection<UUID> transferIds);

    @Query("""
            select t.account.id as accountId, t.type as entryType, sum(t.amount) as total
            from Transaction t
            where t.userId = :userId and t.deletedAt is null and t.occurredOn <= :asOf
            group by t.account.id, t.type
            """)
    List<AccountTypeTotal> totalsByAccount(@Param("userId") UUID userId, @Param("asOf") LocalDate asOf);

    @Query("""
            select t.account.id as accountId, t.type as entryType, sum(t.amount) as total
            from Transaction t
            where t.account.id = :accountId and t.deletedAt is null and t.occurredOn <= :asOf
            group by t.account.id, t.type
            """)
    List<AccountTypeTotal> totalsForAccount(@Param("accountId") UUID accountId, @Param("asOf") LocalDate asOf);

    @Query("""
            select sum(t.amount) from Transaction t
            where t.userId = :userId and t.type = :type and t.deletedAt is null
              and t.occurredOn between :periodStart and :periodEnd
            """)
    BigDecimal sumByType(@Param("userId") UUID userId,
                         @Param("type") TransactionType type,
                         @Param("periodStart") LocalDate periodStart,
                         @Param("periodEnd") LocalDate periodEnd);

    @Query("""
            select sum(t.amount) from Transaction t
            where t.userId = :userId and t.type = :type and t.account.type = :accountType
              and t.deletedAt is null
              and t.occurredOn between :periodStart and :periodEnd
            """)
    BigDecimal sumByTypeAndAccountType(@Param("userId") UUID userId,
                                       @Param("type") TransactionType type,
                                       @Param("accountType") AccountType accountType,
                                       @Param("periodStart") LocalDate periodStart,
                                       @Param("periodEnd") LocalDate periodEnd);

    /** Uma linha por dia que teve lançamentos do tipo informado (alimenta o relatório por dia da semana). */
    @Query("""
            select t.occurredOn as occurredDay, sum(t.amount) as total, count(t) as entries
            from Transaction t
            where t.userId = :userId and t.type = :type and t.deletedAt is null
              and t.occurredOn between :periodStart and :periodEnd
            group by t.occurredOn
            """)
    List<DailyTotal> dailyTotals(@Param("userId") UUID userId,
                                 @Param("type") TransactionType type,
                                 @Param("periodStart") LocalDate periodStart,
                                 @Param("periodEnd") LocalDate periodEnd);

    @Query("""
            select c.id as categoryId, c.name as categoryName, c.icon as icon, c.color as color,
                   sum(t.amount) as total
            from Transaction t join t.category c
            where t.userId = :userId and t.type = :type and t.deletedAt is null
              and t.occurredOn between :periodStart and :periodEnd
            group by c.id, c.name, c.icon, c.color
            order by sum(t.amount) desc
            """)
    List<CategoryTotal> totalsByCategory(@Param("userId") UUID userId,
                                         @Param("type") TransactionType type,
                                         @Param("periodStart") LocalDate periodStart,
                                         @Param("periodEnd") LocalDate periodEnd);

    // ------------------------------------------------------------ integração Pluggy

    /** Inclui excluídos: excluir um importado significa "ignorar", então ele não volta na próxima sincronização. */
    boolean existsByUserIdAndExternalId(UUID userId, String externalId);

    /**
     * Lançamentos ainda não ligados ao banco que podem ser a mesma transação (mesma conta, valor e sentido,
     * numa janela de datas). O desempate fica no TransactionMatcher.
     */
    @Query("""
            select t from Transaction t
            where t.userId = :userId and t.account.id = :accountId and t.deletedAt is null
              and t.externalId is null and t.amount = :amount and t.type in :types
              and t.occurredOn between :from and :to
            """)
    List<Transaction> findMatchCandidates(@Param("userId") UUID userId,
                                          @Param("accountId") UUID accountId,
                                          @Param("amount") BigDecimal amount,
                                          @Param("types") Collection<TransactionType> types,
                                          @Param("from") LocalDate from,
                                          @Param("to") LocalDate to);

    @EntityGraph(attributePaths = {"account", "category"})
    List<Transaction> findByUserIdAndNeedsReviewTrueAndDeletedAtIsNullOrderByOccurredOnDescCreatedAtDesc(UUID userId);

    long countByUserIdAndNeedsReviewTrueAndDeletedAtIsNull(UUID userId);

    @Modifying
    @Query("update Transaction t set t.needsReview = false where t.userId = :userId and t.needsReview = true and t.deletedAt is null")
    int clearReview(@Param("userId") UUID userId);
}
