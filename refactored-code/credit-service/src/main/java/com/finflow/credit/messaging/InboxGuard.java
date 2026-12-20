package com.finflow.credit.messaging;

import com.finflow.credit.common.Times;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Component
public class InboxGuard {

    private final ProcessedEventRepository repository;
    private final Clock clock;

    public InboxGuard(ProcessedEventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * Records the event as processed inside the caller's transaction. Returns {@code false} for a redelivery.
     * A concurrent duplicate fails on the primary key, rolls back and is retried, then skipped here.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean firstDelivery(String eventId, String consumer, String eventType) {
        if (repository.existsById(eventId)) {
            return false;
        }
        repository.saveAndFlush(new ProcessedEvent(eventId, consumer, eventType, Times.now(clock)));
        return true;
    }
}
