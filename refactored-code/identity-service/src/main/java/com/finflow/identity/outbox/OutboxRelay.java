package com.finflow.identity.outbox;

import com.finflow.identity.common.web.CorrelationIdFilter;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Polls {@code outbox_events} and publishes to Kafka ({@code acks=all}, idempotent producer).
 * Key = aggregate id, so per-customer ordering holds within a partition. Failed sends are retried
 * with exponential backoff and parked as FAILED after {@code finflow.outbox.max-attempts}.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "finflow.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final int batchSize;
    private final int maxAttempts;
    private final long baseBackoffMs;
    private final long sendTimeoutMs;

    public OutboxRelay(
            OutboxEventRepository outboxEventRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            PlatformTransactionManager transactionManager,
            @Value("${finflow.outbox.batch-size:50}") int batchSize,
            @Value("${finflow.outbox.max-attempts:10}") int maxAttempts,
            @Value("${finflow.outbox.base-backoff-ms:1000}") long baseBackoffMs,
            @Value("${finflow.outbox.send-timeout-ms:10000}") long sendTimeoutMs
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.baseBackoffMs = baseBackoffMs;
        this.sendTimeoutMs = sendTimeoutMs;
    }

    @Scheduled(fixedDelayString = "${finflow.outbox.poll-ms:500}")
    public void relay() {
        try {
            Integer published = transactionTemplate.execute(status -> publishBatch());
            if (published != null && published > 0) {
                log.debug("Outbox relay published={}", published);
            }
        } catch (RuntimeException ex) {
            log.warn("Outbox relay poll failed: {}", ex.getMessage());
        }
    }

    private int publishBatch() {
        List<OutboxEvent> batch = outboxEventRepository.lockDueBatch(Instant.now(), batchSize);
        Set<String> blockedAggregates = new HashSet<>();
        int published = 0;
        for (OutboxEvent event : batch) {
            if (blockedAggregates.contains(event.getAggregateId())) {
                continue;
            }
            if (send(event)) {
                event.markPublished();
                published++;
            } else {
                blockedAggregates.add(event.getAggregateId());
            }
        }
        outboxEventRepository.saveAll(batch);
        return published;
    }

    private boolean send(OutboxEvent event) {
        String previousCorrelationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (event.getCorrelationId() != null) {
            MDC.put(CorrelationIdFilter.MDC_KEY, event.getCorrelationId());
        }
        try {
            ProducerRecord<String, String> record = new ProducerRecord<>(event.getTopic(), event.getAggregateId(), event.getPayload());
            record.headers().add("eventId", event.getEventId().getBytes(StandardCharsets.UTF_8));
            record.headers().add("eventType", event.getEventType().getBytes(StandardCharsets.UTF_8));
            if (event.getCorrelationId() != null) {
                record.headers().add(CorrelationIdFilter.HEADER, event.getCorrelationId().getBytes(StandardCharsets.UTF_8));
            }
            kafkaTemplate.send(record).get(sendTimeoutMs, TimeUnit.MILLISECONDS);
            log.info("Outbox published eventType={} eventId={} aggregateId={}", event.getEventType(), event.getEventId(), event.getAggregateId());
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            event.markAttemptFailed("interrupted", maxAttempts, baseBackoffMs);
            return false;
        } catch (ExecutionException | TimeoutException | RuntimeException ex) {
            Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
            event.markAttemptFailed(cause.getClass().getSimpleName() + ": " + cause.getMessage(), maxAttempts, baseBackoffMs);
            log.warn("Outbox publish failed eventType={} eventId={} attempts={} status={}",
                    event.getEventType(), event.getEventId(), event.getAttempts(), event.getStatus());
            return false;
        } finally {
            if (previousCorrelationId != null) {
                MDC.put(CorrelationIdFilter.MDC_KEY, previousCorrelationId);
            } else {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            }
        }
    }
}
