package com.finflow.notification.common;

import com.finflow.common.observability.CorrelationIds;

public final class CorrelationId {

    public static final String HEADER = CorrelationIds.HEADER;
    public static final String MDC_KEY = CorrelationIds.MDC_KEY;

    private CorrelationId() {
    }

    public static String current() {
        return CorrelationIds.current();
    }

    public static String sanitizeOrGenerate(String candidate) {
        return CorrelationIds.sanitizeOrGenerate(candidate);
    }

    public static void put(String value) {
        CorrelationIds.set(value);
    }

    public static void clear() {
        CorrelationIds.clear();
    }
}
