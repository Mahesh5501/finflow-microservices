package com.finflow.commerce.observability;

import com.finflow.common.observability.CorrelationIds;

/**
 * Correlation id conventions: HTTP/Kafka header {@code X-Correlation-Id}, MDC key {@code correlationId}.
 * Delegates to {@link CorrelationIds}.
 */
public final class CorrelationId {

    public static final String HEADER = CorrelationIds.HEADER;
    public static final String MDC_KEY = CorrelationIds.MDC_KEY;

    private CorrelationId() {
    }

    public static String current() {
        return CorrelationIds.current();
    }

    public static String currentOrNew() {
        return CorrelationIds.currentOrNew();
    }

    /** Accepts an inbound value only if it is short and log-safe; otherwise a fresh id is generated. */
    public static String sanitizeOrNew(String inbound) {
        return CorrelationIds.sanitizeOrGenerate(inbound);
    }
}
