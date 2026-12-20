package com.finflow.banking.messaging.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.banking.common.web.CorrelationIdFilter;
import com.finflow.banking.messaging.EventEnvelope;
import com.finflow.banking.messaging.EventTypes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Transactional outbox: the envelope row commits atomically with the business change. */
@Service
public class OutboxService {

    private final OutboxEventRepository repository;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final String bankingEventsTopic;

    public OutboxService(OutboxEventRepository repository, ObjectMapper objectMapper, Clock clock,
                         @Value("${finflow.kafka.topics.banking-events:banking.events}") String bankingEventsTopic) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.bankingEventsTopic = bankingEventsTopic;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent enqueue(String eventType, String aggregateType, String aggregateId, Long customerUserId,
                               Object payload) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        String eventId = UUID.randomUUID().toString();
        String correlationId = CorrelationIdFilter.current();
        EventEnvelope envelope = new EventEnvelope(
                eventId,
                eventType,
                1,
                now,
                EventTypes.SOURCE,
                correlationId,
                aggregateType,
                aggregateId,
                customerUserId,
                objectMapper.valueToTree(payload));
        String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize event " + eventType, ex);
        }
        return repository.save(new OutboxEvent(eventId, bankingEventsTopic, eventType, aggregateType, aggregateId,
                aggregateId, json, correlationId, now));
    }
}
