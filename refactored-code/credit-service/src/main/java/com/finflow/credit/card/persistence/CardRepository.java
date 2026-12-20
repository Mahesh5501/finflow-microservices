package com.finflow.credit.card.persistence;

import com.finflow.credit.card.domain.Card;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CardRepository extends JpaRepository<Card, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Card c where c.id = :id")
    Optional<Card> findByIdForUpdate(@Param("id") Long id);

    boolean existsByPanToken(String panToken);

    /** Latest card on the account (replacement cards supersede lost/stolen ones). */
    Optional<Card> findFirstByCardAccountIdOrderByIdDesc(Long cardAccountId);

    List<Card> findByCardAccountIdOrderByIdAsc(Long cardAccountId);

    @Query("select c from Card c where (:customerUserId is null or c.customerUserId = :customerUserId) "
            + "and (c.createdAt < :ts or (c.createdAt = :ts and c.id < :id)) order by c.createdAt desc, c.id desc")
    List<Card> page(@Param("customerUserId") Long customerUserId, @Param("ts") Instant ts, @Param("id") Long id,
                    Pageable pageable);
}
