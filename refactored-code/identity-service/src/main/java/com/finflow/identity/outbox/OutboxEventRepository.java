package com.finflow.identity.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    /**
     * Claims due rows for this relay instance. {@code SKIP LOCKED} lets several instances poll
     * concurrently without publishing the same row twice (MySQL 8). Rows whose aggregate still has
     * an older event waiting for a retry are held back to keep per-aggregate ordering.
     */
    @Query(value = """
            SELECT o.* FROM outbox_events o
             WHERE o.status = 'PENDING'
               AND o.next_attempt_at <= :now
               AND NOT EXISTS (
                     SELECT 1 FROM outbox_events p
                      WHERE p.aggregate_id = o.aggregate_id
                        AND p.status = 'PENDING'
                        AND p.id < o.id
                        AND p.next_attempt_at > :now)
             ORDER BY o.id
             LIMIT :limit
             FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> lockDueBatch(@Param("now") Instant now, @Param("limit") int limit);

    List<OutboxEvent> findByEventTypeOrderByIdAsc(String eventType);

    List<OutboxEvent> findByAggregateIdOrderByIdAsc(String aggregateId);

    long countByStatus(OutboxStatus status);
}
