package com.finflow.banking.messaging;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

/** Platform Kafka envelope (blueprint section 5). Consumers ignore unknown fields and unknown event types. */
public record EventEnvelope(
        String eventId,
        String eventType,
        int version,
        Instant occurredAt,
        String source,
        String correlationId,
        String aggregateType,
        String aggregateId,
        Long customerUserId,
        JsonNode payload
) {
}
