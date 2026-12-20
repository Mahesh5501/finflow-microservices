package com.finflow.banking.ledger.persistence;

import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalStatus;
import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.ledger.domain.LedgerPosting;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface LedgerPostingRepository extends JpaRepository<LedgerPosting, Long> {

    /** Sum of postings on an account in [from, to) for journals of the given types that are still POSTED; null when none. */
    @Query("""
            select sum(p.amount) from LedgerPosting p join p.journal j
            where p.accountId = :accountId
              and p.direction = :direction
              and j.type in :types
              and j.status = :status
              and p.createdAt >= :from and p.createdAt < :to
            """)
    BigDecimal sumAmount(@Param("accountId") Long accountId,
                         @Param("direction") Direction direction,
                         @Param("types") Collection<JournalType> types,
                         @Param("status") JournalStatus status,
                         @Param("from") Instant from,
                         @Param("to") Instant to);

    @Query("""
            select p from LedgerPosting p join fetch p.journal j
            where p.accountId = :accountId
              and (p.createdAt < :createdAt or (p.createdAt = :createdAt and p.id < :id))
            order by p.createdAt desc, p.id desc
            """)
    List<LedgerPosting> pageByAccount(@Param("accountId") Long accountId,
                                      @Param("createdAt") Instant createdAt,
                                      @Param("id") long id,
                                      Pageable pageable);

    @Query("""
            select p from LedgerPosting p
            where p.accountId = :accountId and p.createdAt < :before
            order by p.createdAt desc, p.id desc
            """)
    List<LedgerPosting> latestBefore(@Param("accountId") Long accountId,
                                     @Param("before") Instant before,
                                     Pageable pageable);

    @Query("""
            select p from LedgerPosting p join fetch p.journal j
            where p.accountId = :accountId and p.createdAt >= :from and p.createdAt < :to
            order by p.createdAt asc, p.id asc
            """)
    List<LedgerPosting> findRange(@Param("accountId") Long accountId,
                                  @Param("from") Instant from,
                                  @Param("to") Instant to,
                                  Pageable pageable);

    @Query("select p from LedgerPosting p where p.journal.id = :journalId order by p.id asc")
    List<LedgerPosting> findByJournalId(@Param("journalId") String journalId);
}
