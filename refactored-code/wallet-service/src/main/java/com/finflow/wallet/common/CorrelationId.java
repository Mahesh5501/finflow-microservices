package com.finflow.wallet.common;

import com.finflow.common.observability.CorrelationIds;

/**
 * Correlation id helpers shared by the HTTP filter, outbox writer and Kafka listeners.
 * Delegates to {@link CorrelationIds}.
 */
public final class CorrelationId {

    public static final String HEADER = CorrelationIds.HEADER;
    public static final String MDC_KEY = CorrelationIds.MDC_KEY;

    private CorrelationId() {
    }

    public static String sanitizeOrGenerate(String candidate) {
        return CorrelationIds.sanitizeOrGenerate(candidate);
    }

    public static String current() {
        return CorrelationIds.current();
    }

    public static String currentOrNew() {
        return CorrelationIds.currentOrNew();
    }

    public static void set(String correlationId) {
        CorrelationIds.set(correlationId);
    }

    public static void clear() {
        CorrelationIds.clear();
    }
}
