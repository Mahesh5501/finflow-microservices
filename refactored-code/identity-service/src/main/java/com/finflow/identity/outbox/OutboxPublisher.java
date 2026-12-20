package com.finflow.identity.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.identity.common.web.CorrelationIdFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes an event envelope into {@code outbox_events}. Must run inside the caller's business
 * transaction ({@link Propagation#MANDATORY}) so the event commits or rolls back with the change.
 * Payloads must never contain secrets, tokens or document numbers.
 */
@Component
public class OutboxPublisher {

    public static final String SOURCE = "identity-service";
    public static final int ENVELOPE_VERSION = 1;

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final String topic;

    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            @Value("${identity.events.topic:identity.events}") String topic
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent publish(String eventType, String aggregateType, String aggregateId, Long customerUserId,
                               Map<String, Object> payload) {
        String eventId = UUID.randomUUID().toString();
        String correlationId = CorrelationIdFilter.current();

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", eventType);
        envelope.put("version", ENVELOPE_VERSION);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("source", SOURCE);
        envelope.put("correlationId", correlationId);
        envelope.put("aggregateType", aggregateType);
        envelope.put("aggregateId", aggregateId);
        envelope.put("customerUserId", customerUserId);
        envelope.put("payload", payload);

        try {
            String json = objectMapper.writeValueAsString(envelope);
            return outboxEventRepository.save(new OutboxEvent(eventId, eventType, topic, aggregateType, aggregateId,
                    correlationId, json));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize outbox event " + eventType, e);
        }
    }
}
