package com.finflow.credit.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

/** Parsed inbound envelope. Unknown fields are ignored; missing eventId/eventType is a poison message. */
public record EventEnvelope(String eventId, String eventType, int version, String correlationId,
                            String aggregateId, Long customerUserId, JsonNode payload) {

    public static EventEnvelope parse(ObjectMapper mapper, String json) throws JsonProcessingException {
        JsonNode root = mapper.readTree(json);
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Event is not a JSON object");
        }
        String eventId = text(root, "eventId");
        String eventType = text(root, "eventType");
        if (eventId == null || eventType == null) {
            throw new IllegalArgumentException("Event envelope missing eventId/eventType");
        }
        JsonNode customer = root.get("customerUserId");
        return new EventEnvelope(eventId, eventType, root.path("version").asInt(1), text(root, "correlationId"),
                text(root, "aggregateId"),
                customer == null || customer.isNull() ? null : customer.asLong(),
                root.path("payload"));
    }

    public String payloadText(String field) {
        return text(payload, field);
    }

    public Long payloadLong(String field) {
        JsonNode node = payload.get(field);
        if (node == null || node.isNull() || node.asText().isBlank()) {
            return null;
        }
        return node.isNumber() ? node.asLong() : Long.valueOf(node.asText().trim());
    }

    public BigDecimal payloadDecimal(String field) {
        JsonNode node = payload.get(field);
        if (node == null || node.isNull() || node.asText().isBlank()) {
            return null;
        }
        return node.isNumber() ? node.decimalValue() : new BigDecimal(node.asText().trim());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
