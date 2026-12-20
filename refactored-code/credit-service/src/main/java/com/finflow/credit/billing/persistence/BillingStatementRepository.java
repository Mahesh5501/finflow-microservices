package com.finflow.credit.billing.persistence;

import com.finflow.credit.billing.domain.BillingStatement;
import com.finflow.credit.billing.domain.StatementStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface BillingStatementRepository extends JpaRepository<BillingStatement, Long> {

    Optional<BillingStatement> findByCardAccountIdAndStatementDate(Long cardAccountId, LocalDate statementDate);

    Optional<BillingStatement> findFirstByCardAccountIdAndStatementDateLessThanOrderByStatementDateDesc(
            Long cardAccountId, LocalDate statementDate);

    Optional<BillingStatement> findFirstByCardAccountIdOrderByStatementDateDesc(Long cardAccountId);

    /** Latest statements past due with the minimum still unpaid and no late fee yet. */
    @Query("select s.id from BillingStatement s where s.dueDate < :asOf and s.status = :status "
            + "and s.minimumDue > 0 and s.lateFeeChargedAt is null and not exists ("
            + "select n.id from BillingStatement n where n.cardAccountId = s.cardAccountId "
            + "and n.statementDate > s.statementDate) order by s.id")
    List<Long> findLateFeeCandidates(@Param("asOf") LocalDate asOf, @Param("status") StatementStatus status);

    @Query("select s from BillingStatement s where s.cardAccountId = :accountId "
            + "and (s.createdAt < :ts or (s.createdAt = :ts and s.id < :id)) order by s.createdAt desc, s.id desc")
    List<BillingStatement> page(@Param("accountId") Long accountId, @Param("ts") Instant ts, @Param("id") Long id,
                                Pageable pageable);
}
