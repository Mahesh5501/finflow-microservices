package com.finflow.wallet.outbox;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

import java.time.Instant;
import java.util.List;

public interface OutboxRepository extends JpaRepository<OutboxEvent, String> {

    /** lock.timeout=-2 → {@code FOR UPDATE SKIP LOCKED} on MySQL 8, so several relay instances never double-send a row. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select o from OutboxEvent o
            where o.status = com.finflow.wallet.outbox.OutboxStatus.NEW and o.nextAttemptAt <= :now
            order by o.createdAt asc
            """)
    List<OutboxEvent> lockDueBatch(Instant now, Pageable pageable);

    List<OutboxEvent> findByEventTypeOrderByCreatedAtAsc(String eventType);

    List<OutboxEvent> findByAggregateIdOrderByCreatedAtAsc(String aggregateId);

    long countByEventType(String eventType);
}
