package com.finflow.banking.messaging.inbox;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

/**
 * Consumer-side idempotency. {@link #markProcessed} inserts into processed_events inside the caller's transaction,
 * so the side effect and the dedupe marker commit together. A concurrent duplicate fails on the primary key and
 * is retried by the container, at which point it is skipped.
 */
@Service
public class InboxService {

    private final ProcessedEventRepository repository;
    private final Clock clock;

    @PersistenceContext
    private EntityManager entityManager;

    public InboxService(ProcessedEventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean markProcessed(String eventId, String consumer) {
        if (repository.existsById(eventId)) {
            return false;
        }
        entityManager.persist(new ProcessedEvent(eventId, consumer, clock.instant().truncatedTo(ChronoUnit.MILLIS)));
        entityManager.flush();
        return true;
    }

    @Transactional(readOnly = true)
    public boolean isProcessed(String eventId) {
        return repository.existsById(eventId);
    }
}
