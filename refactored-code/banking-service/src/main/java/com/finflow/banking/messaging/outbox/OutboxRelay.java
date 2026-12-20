package com.finflow.banking.messaging.outbox;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Polls NEW outbox rows and publishes them with acks=all + idempotent producer. A failed send is retried with
 * exponential backoff and marked FAILED after {@code max-attempts}. The batch stops at the first failure to keep
 * per-aggregate ordering.
 */
@Component
@ConditionalOnProperty(name = "finflow.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(5);

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final int batchSize;
    private final int maxAttempts;
    private final long sendTimeoutMs;

    public OutboxRelay(OutboxEventRepository repository,
                       KafkaTemplate<String, String> kafkaTemplate,
                       TransactionTemplate transactionTemplate,
                       Clock clock,
                       @Value("${finflow.outbox.batch-size:100}") int batchSize,
                       @Value("${finflow.outbox.max-attempts:10}") int maxAttempts,
                       @Value("${finflow.outbox.send-timeout-ms:10000}") long sendTimeoutMs) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.sendTimeoutMs = sendTimeoutMs;
    }

    @Scheduled(fixedDelayString = "${finflow.outbox.poll-ms:500}")
    public void relay() {
        try {
            Integer published = transactionTemplate.execute(status -> publishBatch());
            if (published != null && published > 0) {
                log.debug("Outbox relay published {} events", published);
            }
        } catch (Exception ex) {
            log.warn("Outbox relay cycle failed: {}", ex.getClass().getSimpleName());
        }
    }

    int publishBatch() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        List<OutboxEvent> batch = repository.claimBatch(now, batchSize);
        int published = 0;
        for (OutboxEvent event : batch) {
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(event.getTopic(), event.getMessageKey(),
                        event.getPayload());
                record.headers().add(new RecordHeader("eventId", bytes(event.getEventId())));
                record.headers().add(new RecordHeader("eventType", bytes(event.getEventType())));
                if (event.getCorrelationId() != null) {
                    record.headers().add(new RecordHeader("X-Correlation-Id", bytes(event.getCorrelationId())));
                }
                kafkaTemplate.send(record).get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                event.markPublished(clock.instant().truncatedTo(ChronoUnit.MILLIS));
                published++;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                failed(event, ex, now);
                break;
            } catch (Exception ex) {
                failed(event, ex, now);
                break;
            }
        }
        return published;
    }

    private void failed(OutboxEvent event, Exception ex, Instant now) {
        long backoffMs = Math.min(MAX_BACKOFF.toMillis(), 1000L * (1L << Math.min(event.getAttempts(), 16)));
        event.markAttemptFailed(ex.getClass().getSimpleName() + ": " + ex.getMessage(), now.plusMillis(backoffMs),
                maxAttempts);
        log.warn("Outbox publish failed eventId={} type={} attempts={} status={}", event.getEventId(),
                event.getEventType(), event.getAttempts(), event.getStatus());
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
