package com.finflow.wallet.outbox;

import com.finflow.wallet.common.Money;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Polls {@code outbox_events} and publishes with {@code acks=all} + idempotent producer.
 * Rows are locked with SKIP LOCKED for the duration of the batch so concurrent relays do not double-send;
 * a crash between send and commit re-sends (at-least-once) and consumers dedupe on {@code eventId}.
 */
@Component
@ConditionalOnProperty(name = "finflow.outbox.enabled", havingValue = "true")
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final int batchSize;
    private final int maxAttempts;
    private final long sendTimeoutMs;

    public OutboxRelay(
            OutboxRepository outboxRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${finflow.outbox.batch-size:50}") int batchSize,
            @Value("${finflow.outbox.max-attempts:10}") int maxAttempts,
            @Value("${finflow.outbox.send-timeout-ms:10000}") long sendTimeoutMs
    ) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.sendTimeoutMs = sendTimeoutMs;
    }

    @Scheduled(fixedDelayString = "${finflow.outbox.poll-ms:500}")
    @Transactional
    public void relay() {
        Instant now = Money.now();
        List<OutboxEvent> batch = outboxRepository.lockDueBatch(now, PageRequest.of(0, batchSize));
        for (OutboxEvent event : batch) {
            try {
                ProducerRecord<String, String> record =
                        new ProducerRecord<>(event.getTopic(), event.getMessageKey(), event.getPayload());
                record.headers().add("eventType", event.getEventType().getBytes(StandardCharsets.UTF_8));
                record.headers().add("eventId", event.getId().getBytes(StandardCharsets.UTF_8));
                if (event.getCorrelationId() != null) {
                    record.headers().add("X-Correlation-Id", event.getCorrelationId().getBytes(StandardCharsets.UTF_8));
                }
                kafkaTemplate.send(record).get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                event.markPublished(Money.now());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                event.markAttemptFailed("interrupted", maxAttempts, Money.now());
                return;
            } catch (Exception ex) {
                event.markAttemptFailed(ex.getClass().getSimpleName() + ": " + ex.getMessage(), maxAttempts, Money.now());
                log.warn("Outbox publish failed id={} type={} attempts={} status={}",
                        event.getId(), event.getEventType(), event.getAttempts(), event.getStatus());
            }
        }
    }
}
