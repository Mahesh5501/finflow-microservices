package com.finflow.credit.messaging;

import com.finflow.credit.common.Times;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Publishes pending outbox rows (acks=all, idempotent producer) and retries with exponential backoff. */
@Component
@ConditionalOnProperty(name = "finflow.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final long MAX_BACKOFF_SECONDS = 300;

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final int batchSize;
    private final int maxAttempts;
    private final long sendTimeoutMs;

    public OutboxRelay(OutboxEventRepository repository, KafkaTemplate<String, String> kafkaTemplate,
                       PlatformTransactionManager transactionManager, Clock clock,
                       @Value("${finflow.outbox.batch-size:100}") int batchSize,
                       @Value("${finflow.outbox.max-attempts:10}") int maxAttempts,
                       @Value("${finflow.outbox.send-timeout-ms:10000}") long sendTimeoutMs) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.sendTimeoutMs = sendTimeoutMs;
    }

    @Scheduled(fixedDelayString = "${finflow.outbox.poll-ms:500}")
    public void relay() {
        Integer published;
        do {
            published = transactionTemplate.execute(status -> publishBatch());
        } while (published != null && published >= batchSize);
    }

    int publishBatch() {
        Instant now = Times.now(clock);
        List<OutboxEvent> batch = repository.lockNextBatch(now, batchSize);
        for (OutboxEvent event : batch) {
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(event.getTopic(), event.getMessageKey(),
                        event.getPayload());
                record.headers().add("eventId", bytes(event.getEventId()));
                record.headers().add("eventType", bytes(event.getEventType()));
                if (event.getCorrelationId() != null) {
                    record.headers().add("X-Correlation-Id", bytes(event.getCorrelationId()));
                }
                kafkaTemplate.send(record).get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                event.markPublished(Times.now(clock));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                event.markAttemptFailed("interrupted", now.plusSeconds(1), maxAttempts);
                break;
            } catch (Exception ex) {
                long backoff = Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(event.getAttempts() + 1, 16));
                event.markAttemptFailed(ex.getClass().getSimpleName() + ": " + ex.getMessage(),
                        now.plus(Duration.ofSeconds(backoff)), maxAttempts);
                log.warn("Outbox publish failed eventId={} type={} attempts={} status={}",
                        event.getEventId(), event.getEventType(), event.getAttempts(), event.getStatus());
            }
        }
        return batch.size();
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
