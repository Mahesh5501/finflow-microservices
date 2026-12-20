package com.finflow.commerce.integration.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.commerce.observability.CorrelationId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes the blueprint envelope into {@code domain_event_outbox}. Joins the caller's transaction so the
 * business change and the event intent commit (or roll back) together.
 */
@Component
public class OutboxCommerceEventPublisher implements CommerceEventPublisher {

    static final String AGGREGATE_TYPE = "ORDER";

    private final DomainEventOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public OutboxCommerceEventPublisher(
            DomainEventOutboxRepository outboxRepository,
            ObjectMapper objectMapper
    ) {
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void publish(CommerceDomainEvent event) {
        String eventId = UUID.randomUUID().toString();
        String correlationId = CorrelationId.currentOrNew();
        String aggregateId = String.valueOf(event.orderId());
        EventEnvelope envelope = new EventEnvelope(
                eventId,
                event.type().wireType(),
                EventEnvelope.CURRENT_VERSION,
                event.occurredAt(),
                EventEnvelope.SOURCE,
                correlationId,
                AGGREGATE_TYPE,
                aggregateId,
                event.customerUserId(),
                payload(event)
        );
        try {
            outboxRepository.save(new DomainEventOutbox(
                    eventId,
                    envelope.eventType(),
                    AGGREGATE_TYPE,
                    aggregateId,
                    correlationId,
                    objectMapper.writeValueAsString(envelope)
            ));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize commerce event envelope", ex);
        }
    }

    private static Map<String, Object> payload(CommerceDomainEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", event.orderId());
        payload.put("orderNumber", event.orderNumber());
        payload.put("sellerId", event.organisationId());
        payload.put("customerUserId", event.customerUserId());
        payload.put("amount", event.totalAmount());
        payload.put("currency", event.currencyCode());
        if (event.returnId() != null) {
            payload.put("returnId", event.returnId());
        }
        if (event.reason() != null) {
            payload.put("reason", event.reason());
        }
        return payload;
    }
}
