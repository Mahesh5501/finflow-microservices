package com.finflow.commerce.integration.event;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface DomainEventOutboxRepository extends JpaRepository<DomainEventOutbox, Long> {

    List<DomainEventOutbox> findTop50ByStatusOrderByCreatedAtAsc(DomainEventOutboxStatus status);

    List<DomainEventOutbox> findByAggregateKeyOrderByIdAsc(String aggregateKey);

    /**
     * Locks a batch of due rows. Lock timeout -2 is Hibernate's SKIP LOCKED, so concurrent relay
     * instances (multiple pods) never publish the same row at the same time.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            SELECT o FROM DomainEventOutbox o
            WHERE o.status = :status AND o.nextAttemptAt <= :now
            ORDER BY o.createdAt ASC, o.id ASC
            """)
    List<DomainEventOutbox> lockDueBatch(
            @Param("status") DomainEventOutboxStatus status,
            @Param("now") Instant now,
            Pageable pageable
    );
}
