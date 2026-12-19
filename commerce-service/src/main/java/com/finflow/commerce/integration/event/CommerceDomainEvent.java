package com.finflow.commerce.integration.event;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Transport-neutral snapshot of an order-related business fact. The outbox publisher wraps it in the
 * platform {@link EventEnvelope}; this record becomes the envelope {@code payload}. No PII beyond ids.
 */
public record CommerceDomainEvent(
        CommerceEventType type,
        Long orderId,
        String orderNumber,
        Long organisationId,
        Long customerUserId,
        BigDecimal totalAmount,
        String currencyCode,
        Instant occurredAt,
        Long returnId,
        String reason
) {

    public CommerceDomainEvent(
            CommerceEventType type,
            Long orderId,
            String orderNumber,
            Long organisationId,
            Long customerUserId,
            BigDecimal totalAmount,
            String currencyCode,
            Instant occurredAt
    ) {
        this(type, orderId, orderNumber, organisationId, customerUserId, totalAmount, currencyCode, occurredAt,
                null, type == null ? null : type.defaultReason());
    }

    public CommerceDomainEvent withReturn(Long returnId) {
        return new CommerceDomainEvent(type, orderId, orderNumber, organisationId, customerUserId, totalAmount,
                currencyCode, occurredAt, returnId, reason);
    }
}
