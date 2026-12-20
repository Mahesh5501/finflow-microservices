package com.finflow.notification.notification.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationRecordLifecycleTest {

    private static final Instant NOW = Instant.parse("2026-12-18T09:00:00.123456Z");

    private static NotificationRecord email() {
        return new NotificationRecord("evt-1", "banking.transaction.posted", NotificationCategory.TRANSACTION,
                NotificationChannel.EMAIL, 42L, "s", "b", "cid", "banking.events", NOW);
    }

    @Test
    void newExternalChannelIsPendingAndDueImmediately() {
        NotificationRecord record = email();

        assertThat(record.getStatus()).isEqualTo(NotificationStatus.PENDING);
        assertThat(record.getDedupeKey()).isEqualTo("evt-1:EMAIL");
        assertThat(record.getNextAttemptAt()).isEqualTo(record.getCreatedAt());
        assertThat(record.getCreatedAt().getNano() % 1_000_000).isZero();
    }

    @Test
    void inAppIsStoredAsSent() {
        NotificationRecord record = new NotificationRecord("evt-1", "x", NotificationCategory.ACCOUNT,
                NotificationChannel.IN_APP, 42L, "s", "b", null, null, NOW);

        assertThat(record.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(record.isUnread()).isTrue();
    }

    @Test
    void failedThenDeadAfterMaxAttempts() {
        NotificationRecord record = email();

        record.markFailed("smtp down", 3, NOW.plusSeconds(30), NOW);
        assertThat(record.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(record.getAttempts()).isEqualTo(1);
        assertThat(record.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(30));

        record.markFailed("smtp down", 3, NOW.plusSeconds(60), NOW);
        assertThat(record.getStatus()).isEqualTo(NotificationStatus.FAILED);

        record.markFailed("smtp down", 3, NOW.plusSeconds(120), NOW);
        assertThat(record.getStatus()).isEqualTo(NotificationStatus.DEAD);
        assertThat(record.getAttempts()).isEqualTo(3);
        assertThat(record.getNextAttemptAt()).isNull();
        assertThat(record.isDeliverable()).isFalse();
    }

    @Test
    void adminResetOnlyFromDead() {
        NotificationRecord record = email();
        assertThatThrownBy(() -> record.resetForRetry(NOW)).isInstanceOf(IllegalStateException.class);

        record.markFailed("x", 1, null, NOW);
        assertThat(record.getStatus()).isEqualTo(NotificationStatus.DEAD);

        record.resetForRetry(NOW);
        assertThat(record.getStatus()).isEqualTo(NotificationStatus.PENDING);
        assertThat(record.getAttempts()).isZero();
        assertThat(record.isDeliverable()).isTrue();
    }

    @Test
    void sentClearsError() {
        NotificationRecord record = email();
        record.markFailed("x", 5, NOW, NOW);

        record.markSent(NOW);

        assertThat(record.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(record.getLastError()).isNull();
        assertThat(record.getAttempts()).isEqualTo(2);
    }
}
