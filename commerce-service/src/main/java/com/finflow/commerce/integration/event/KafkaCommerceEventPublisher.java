package com.finflow.commerce.integration.event;

import com.finflow.commerce.observability.CorrelationId;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Publishes the stored envelope JSON to {@code commerce.events}, keyed by aggregate id (order id) so
 * per-order ordering holds. Correlation id, event id and event type are also sent as Kafka headers.
 */
@Component
@ConditionalOnProperty(name = "commerce.events.kafka-enabled", havingValue = "true")
public class KafkaCommerceEventPublisher implements DomainEventTransport {

    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topic;

    public KafkaCommerceEventPublisher(
            KafkaTemplate<String, String> commerceEventKafkaTemplate,
            @Value("${commerce.events.topic:commerce.events}") String topic
    ) {
        this.kafkaTemplate = commerceEventKafkaTemplate;
        this.topic = topic;
    }

    @Override
    public void send(DomainEventOutbox row) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, row.getAggregateKey(), row.getPayload());
        if (row.getCorrelationId() != null) {
            record.headers().add(CorrelationId.HEADER, row.getCorrelationId().getBytes(StandardCharsets.UTF_8));
            record.headers().add(CorrelationId.MDC_KEY, row.getCorrelationId().getBytes(StandardCharsets.UTF_8));
        }
        record.headers().add("eventId", row.getEventId().getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventType", row.getEventType().getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }
}
