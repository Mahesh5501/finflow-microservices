package com.finflow.wallet.ledger;

import com.finflow.wallet.wallet.domain.Direction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public interface PostingRepository extends JpaRepository<Posting, Long> {

    @Query("""
            select p from Posting p join fetch p.journal
            where p.accountId = :accountId
            order by p.createdAt desc, p.id desc
            """)
    List<Posting> findFirstPage(Long accountId, Pageable pageable);

    @Query("""
            select p from Posting p join fetch p.journal
            where p.accountId = :accountId
              and (p.createdAt < :createdAt or (p.createdAt = :createdAt and p.id < :id))
            order by p.createdAt desc, p.id desc
            """)
    List<Posting> findPageAfter(Long accountId, Instant createdAt, Long id, Pageable pageable);

    List<Posting> findByJournalIdOrderByIdAsc(Long journalId);

    @Query("""
            select coalesce(sum(p.amount), 0) from Posting p
            where p.accountId = :accountId and p.direction = :direction and p.createdAt >= :from
            """)
    BigDecimal sumSince(Long accountId, Direction direction, Instant from);

    @Query("select coalesce(sum(p.amount), 0) from Posting p where p.direction = :direction")
    BigDecimal sumAll(Direction direction);

    @Query("""
            select coalesce(sum(case when p.direction = com.finflow.wallet.wallet.domain.Direction.DEBIT
                                     then p.amount else -p.amount end), 0)
            from Posting p where p.journal.id = :journalId
            """)
    BigDecimal netForJournal(Long journalId);
}
