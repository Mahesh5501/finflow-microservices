package com.finflow.credit.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.credit.common.CorrelationIdFilter;
import com.finflow.credit.common.Times;
import com.finflow.credit.config.Topics;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional outbox writer. Must be called inside the business transaction (MANDATORY) so the event exists iff
 * the state change committed. Payloads must never contain PAN, CVV, PIN or secrets (cards: {@code cardLast4} only).
 */
@Service
public class OutboxService {

    public static final String SOURCE = "credit-service";
    public static final int VERSION = 1;

    private final OutboxEventRepository repository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxService(OutboxEventRepository repository, ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** Domain event on {@code credit.events}, keyed by aggregate id. */
    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent creditEvent(String eventType, String aggregateType, Object aggregateId, Long customerUserId,
                                   Map<String, Object> payload) {
        String id = String.valueOf(aggregateId);
        return enqueue(Topics.CREDIT_EVENTS, id, eventType, aggregateType, id, customerUserId, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent enqueue(String topic, String messageKey, String eventType, String aggregateType,
                               String aggregateId, Long customerUserId, Map<String, Object> payload) {
        Instant now = Times.now(clock);
        String eventId = UUID.randomUUID().toString();
        String correlationId = CorrelationIdFilter.currentOrNew();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", eventType);
        envelope.put("version", VERSION);
        envelope.put("occurredAt", now.toString());
        envelope.put("source", SOURCE);
        envelope.put("correlationId", correlationId);
        envelope.put("aggregateType", aggregateType);
        envelope.put("aggregateId", aggregateId);
        envelope.put("customerUserId", customerUserId);
        envelope.put("payload", payload);
        String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize event " + eventType, ex);
        }
        return repository.save(new OutboxEvent(eventId, topic, messageKey, eventType, aggregateType, aggregateId,
                correlationId, json, now));
    }
}
