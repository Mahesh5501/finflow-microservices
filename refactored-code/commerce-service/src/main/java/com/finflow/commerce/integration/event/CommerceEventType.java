package com.finflow.commerce.integration.event;

/**
 * Internal commerce event kinds and the blueprint wire {@code eventType} each one is published as on
 * {@code commerce.events}. Several internal kinds intentionally share a wire type and are told apart by
 * the payload {@code reason} (an expired reservation is a cancellation; a completed return is a refund).
 * {@code commerce.order.fulfilled} is additive: blueprint consumers ignore unknown event types.
 */
public enum CommerceEventType {
    ORDER_PLACED("commerce.order.placed", null),
    ORDER_PAID("commerce.order.paid", null),
    ORDER_CANCELLED("commerce.order.cancelled", "CUSTOMER_CANCELLED"),
    ORDER_EXPIRED("commerce.order.cancelled", "RESERVATION_EXPIRED"),
    ORDER_REFUNDED("commerce.order.refunded", "ORDER_CANCELLED"),
    RETURN_APPROVED("commerce.return.approved", null),
    RETURN_COMPLETED("commerce.order.refunded", "RETURN_COMPLETED"),
    ORDER_FULFILLED("commerce.order.fulfilled", null);

    private final String wireType;
    private final String defaultReason;

    CommerceEventType(String wireType, String defaultReason) {
        this.wireType = wireType;
        this.defaultReason = defaultReason;
    }

    public String wireType() {
        return wireType;
    }

    public String defaultReason() {
        return defaultReason;
    }
}
