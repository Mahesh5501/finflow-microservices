package com.finflow.commerce.integration.event;

import java.time.Instant;
import java.util.Map;

/**
 * Platform Kafka envelope (blueprint section 5). Serialized once at outbox-write time and published verbatim.
 */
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
        Map<String, Object> payload
) {
    public static final String SOURCE = "commerce-service";
    public static final int CURRENT_VERSION = 1;
}
