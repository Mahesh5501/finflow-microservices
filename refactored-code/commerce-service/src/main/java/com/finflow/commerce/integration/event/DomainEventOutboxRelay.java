package com.finflow.commerce.integration.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Polls {@code domain_event_outbox} and publishes due rows through the active {@link DomainEventTransport}.
 * Rows are locked with SKIP LOCKED for the duration of the batch so several instances can run safely.
 * Delivery is at-least-once (a crash after send but before commit republishes); consumers dedupe on eventId.
 * Failed sends back off exponentially and become FAILED after {@code outbox-max-attempts}.
 */
@Component
public class DomainEventOutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(DomainEventOutboxRelay.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(5);
    private static final int BATCH_SIZE = 50;

    private final DomainEventOutboxRepository outboxRepository;
    private final DomainEventTransport transport;
    private final TransactionTemplate transactionTemplate;
    private final int maxAttempts;
    private final long pollMs;

    public DomainEventOutboxRelay(
            DomainEventOutboxRepository outboxRepository,
            DomainEventTransport transport,
            TransactionTemplate transactionTemplate,
            @Value("${commerce.events.outbox-max-attempts:10}") int maxAttempts,
            @Value("${commerce.events.outbox-poll-ms:500}") long pollMs
    ) {
        this.outboxRepository = outboxRepository;
        this.transport = transport;
        this.transactionTemplate = transactionTemplate;
        this.maxAttempts = maxAttempts;
        this.pollMs = Math.max(pollMs, 100);
    }

    @Scheduled(fixedDelayString = "${commerce.events.outbox-poll-ms:500}")
    public void drain() {
        transactionTemplate.executeWithoutResult(status -> {
            List<DomainEventOutbox> batch = outboxRepository.lockDueBatch(
                    DomainEventOutboxStatus.PENDING, Instant.now(), PageRequest.of(0, BATCH_SIZE));
            for (DomainEventOutbox row : batch) {
                publishOne(row);
            }
        });
    }

    private void publishOne(DomainEventOutbox row) {
        try {
            transport.send(row);
            row.markPublished();
        } catch (Exception ex) {
            log.warn("Outbox relay failed id={} eventId={} type={} attempt={}: {}",
                    row.getId(), row.getEventId(), row.getEventType(), row.getAttempts() + 1, ex.getMessage());
            if (row.getAttempts() + 1 >= maxAttempts) {
                row.markFailed(ex.getMessage());
            } else {
                row.markPendingForRetry(ex.getMessage(), backoff(row.getAttempts()));
            }
        }
        outboxRepository.save(row);
    }

    private Duration backoff(int attemptsSoFar) {
        long factor = 1L << Math.min(attemptsSoFar, 16);
        Duration delay = Duration.ofMillis(pollMs * factor);
        return delay.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : delay;
    }
}
