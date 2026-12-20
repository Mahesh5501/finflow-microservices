package com.finflow.wallet.inbox;

import com.finflow.wallet.common.Money;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotent-consumer guard. {@link #firstDelivery} inserts the event id and flushes; a concurrent
 * duplicate fails on the primary key and its whole transaction (side effect included) rolls back.
 */
@Component
public class InboxGuard {

    private final ProcessedEventRepository repository;

    public InboxGuard(ProcessedEventRepository repository) {
        this.repository = repository;
    }

    /** @return false if this event id was already processed (skip side effects). */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean firstDelivery(String eventId, String consumer) {
        if (repository.existsById(eventId)) {
            return false;
        }
        repository.saveAndFlush(new ProcessedEvent(eventId, consumer, Money.now()));
        return true;
    }
}
