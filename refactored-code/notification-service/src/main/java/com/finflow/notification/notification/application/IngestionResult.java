package com.finflow.notification.notification.application;

import java.util.List;

public record IngestionResult(Outcome outcome, List<Long> dispatchIds) {

    public enum Outcome {
        /** Notifications were created (possibly zero channels after preferences). */
        NOTIFIED,
        /** eventId already processed by this consumer. */
        DUPLICATE,
        /** Unknown type/version, internal saga event or no recipient: marked processed, nothing created. */
        IGNORED
    }

    public static IngestionResult notified(List<Long> dispatchIds) {
        return new IngestionResult(Outcome.NOTIFIED, List.copyOf(dispatchIds));
    }

    public static IngestionResult duplicate() {
        return new IngestionResult(Outcome.DUPLICATE, List.of());
    }

    public static IngestionResult ignored() {
        return new IngestionResult(Outcome.IGNORED, List.of());
    }
}
