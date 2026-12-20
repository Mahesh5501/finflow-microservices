package com.finflow.notification.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.finflow.notification.event.EventEnvelope;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class TestEvents {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    private TestEvents() {
    }

    public static EventEnvelope envelope(String eventId, String eventType, Long customerUserId, Map<String, ?> payload) {
        JsonNode node = MAPPER.valueToTree(payload);
        return new EventEnvelope(eventId, eventType, 1, Instant.now(), "test", UUID.randomUUID().toString(),
                "TEST", "AGG-1", customerUserId, node);
    }

    public static EventEnvelope registered(long userId, String email, String phone) {
        return envelope(UUID.randomUUID().toString(), "identity.customer.registered", userId,
                Map.of("userId", userId, "email", email, "fullName", "Test User", "phone", phone));
    }

    public static EventEnvelope transactionPosted(String eventId, long userId) {
        return envelope(eventId, "banking.transaction.posted", userId, Map.of(
                "transactionId", "TXN-" + eventId,
                "accountId", "ACC-1",
                "type", "DEPOSIT",
                "direction", "CREDIT",
                "amount", "250.00",
                "currency", "INR",
                "balanceAfter", "1250.00",
                "reference", "REF-1"));
    }

    public static String json(EventEnvelope envelope) {
        try {
            ObjectNode node = MAPPER.valueToTree(envelope);
            node.put("occurredAt", envelope.occurredAt().toString());
            return MAPPER.writeValueAsString(node);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
