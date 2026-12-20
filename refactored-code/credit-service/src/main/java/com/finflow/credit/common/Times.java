package com.finflow.credit.common;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public final class Times {

    private Times() {
    }

    /** Millisecond precision so persisted timestamps round-trip exactly through cursors. */
    public static Instant now(Clock clock) {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock);
    }

    /** First instant of the day after {@code date} in the clock zone (exclusive upper bound). */
    public static Instant endExclusive(LocalDate date, Clock clock) {
        return date.plusDays(1).atStartOfDay(clock.getZone()).toInstant();
    }

    public static LocalDate dateOf(Instant instant, Clock clock) {
        return instant.atZone(clock.getZone()).toLocalDate();
    }
}
