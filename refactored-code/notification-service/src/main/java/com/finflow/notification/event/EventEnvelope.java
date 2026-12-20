package com.finflow.notification.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.time.Instant;

/**
 * Platform event envelope (blueprint section 5). Unknown fields are ignored for forward compatibility.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventEnvelope(
        String eventId,
        String eventType,
        Integer version,
        Instant occurredAt,
        String source,
        String correlationId,
        String aggregateType,
        String aggregateId,
        Long customerUserId,
        JsonNode payload
) {

    public int versionOrDefault() {
        return version == null ? 1 : version;
    }

    public JsonNode payloadOrEmpty() {
        return payload == null || payload.isNull() ? JsonNodeFactory.instance.objectNode() : payload;
    }

    public String payloadText(String field) {
        JsonNode node = payloadOrEmpty().get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String text = node.asText();
        return text == null || text.isBlank() ? null : text;
    }

    public Long payloadLong(String field) {
        JsonNode node = payloadOrEmpty().get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.canConvertToLong()) {
            return node.asLong();
        }
        try {
            return Long.valueOf(node.asText().trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
