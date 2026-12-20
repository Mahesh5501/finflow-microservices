package com.finflow.wallet.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.finflow.wallet.common.CorrelationId;
import com.finflow.wallet.common.Money;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Appends blueprint envelopes to {@code outbox_events} inside the caller's transaction.
 * The relay publishes them after commit; nothing is sent to Kafka directly from business code.
 */
@Component
public class OutboxWriter {

    public static final String AGGREGATE_WALLET = "WALLET";
    public static final String AGGREGATE_SAGA = "BANK_TRANSFER_SAGA";

    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final String walletEventsTopic;
    private final String bankingCommandsTopic;

    public OutboxWriter(
            OutboxRepository outboxRepository,
            ObjectMapper objectMapper,
            @Value("${wallet.kafka.topics.wallet-events}") String walletEventsTopic,
            @Value("${wallet.kafka.topics.banking-commands}") String bankingCommandsTopic
    ) {
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.walletEventsTopic = walletEventsTopic;
        this.bankingCommandsTopic = bankingCommandsTopic;
    }

    /** {@code wallet.events}, keyed by wallet id so per-wallet ordering holds. */
    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent walletEvent(String eventType, Long walletId, Long customerUserId, Map<String, Object> payload) {
        return append(walletEventsTopic, String.valueOf(walletId), eventType, AGGREGATE_WALLET,
                String.valueOf(walletId), customerUserId, payload);
    }

    /** {@code banking.commands}, keyed by saga id (core-banking is idempotent on sagaId). */
    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent bankingCommand(String eventType, String sagaId, Long customerUserId, Map<String, Object> payload) {
        return append(bankingCommandsTopic, sagaId, eventType, AGGREGATE_SAGA, sagaId, customerUserId, payload);
    }

    private OutboxEvent append(
            String topic,
            String key,
            String eventType,
            String aggregateType,
            String aggregateId,
            Long customerUserId,
            Map<String, Object> payload
    ) {
        String eventId = UUID.randomUUID().toString();
        String correlationId = CorrelationId.currentOrNew();
        Instant now = Money.now();

        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("eventId", eventId);
        envelope.put("eventType", eventType);
        envelope.put("version", 1);
        envelope.put("occurredAt", now.toString());
        envelope.put("source", EventTypes.SOURCE);
        envelope.put("correlationId", correlationId);
        envelope.put("aggregateType", aggregateType);
        envelope.put("aggregateId", aggregateId);
        if (customerUserId == null) {
            envelope.putNull("customerUserId");
        } else {
            envelope.put("customerUserId", customerUserId);
        }
        envelope.set("payload", objectMapper.valueToTree(payload));

        String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialise outbox envelope " + eventType, ex);
        }
        return outboxRepository.save(new OutboxEvent(
                eventId, topic, key, eventType, aggregateType, aggregateId, correlationId, json, now));
    }
}
