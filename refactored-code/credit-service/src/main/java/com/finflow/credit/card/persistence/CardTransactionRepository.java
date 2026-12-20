package com.finflow.credit.card.persistence;

import com.finflow.credit.card.domain.CardTransaction;
import com.finflow.credit.card.domain.CardTransactionType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CardTransactionRepository extends JpaRepository<CardTransaction, Long> {

    Optional<CardTransaction> findByCardAccountIdAndMerchantReference(Long cardAccountId, String merchantReference);

    long countByCardAccountIdAndMerchantReference(Long cardAccountId, String merchantReference);

    @Query("select coalesce(sum(t.amount), 0) from CardTransaction t "
            + "where t.originalTransactionId = :originalId and t.type = :type")
    BigDecimal sumByOriginalAndType(@Param("originalId") Long originalId, @Param("type") CardTransactionType type);

    /** Unbilled postings up to the statement cut-off, in posting order. */
    @Query("select t from CardTransaction t where t.cardAccountId = :accountId and t.statementId is null "
            + "and t.postedAt < :before order by t.postedAt asc, t.id asc")
    List<CardTransaction> findUnbilled(@Param("accountId") Long accountId, @Param("before") Instant before);

    @Query("select t from CardTransaction t where t.cardAccountId = :accountId "
            + "and (t.createdAt < :ts or (t.createdAt = :ts and t.id < :id)) order by t.createdAt desc, t.id desc")
    List<CardTransaction> page(@Param("accountId") Long accountId, @Param("ts") Instant ts, @Param("id") Long id,
                               Pageable pageable);
}
