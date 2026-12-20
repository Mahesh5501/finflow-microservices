package com.finflow.banking.messaging.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    /** Claims a batch for this relay instance; SKIP LOCKED lets several instances relay concurrently. */
    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'NEW' AND next_attempt_at <= :now
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> claimBatch(@Param("now") Instant now, @Param("limit") int limit);

    List<OutboxEvent> findByEventTypeOrderByIdAsc(String eventType);

    List<OutboxEvent> findByAggregateIdOrderByIdAsc(String aggregateId);
}
