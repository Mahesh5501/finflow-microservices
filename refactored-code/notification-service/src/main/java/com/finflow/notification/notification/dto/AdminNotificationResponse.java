package com.finflow.notification.notification.dto;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.NotificationStatus;

import java.time.Instant;

/** Operator view: delivery metadata only, no message body. */
public record AdminNotificationResponse(
        Long id,
        String eventId,
        String eventType,
        NotificationCategory category,
        NotificationChannel channel,
        Long customerUserId,
        NotificationStatus status,
        int attempts,
        String lastError,
        Instant nextAttemptAt,
        Instant sentAt,
        String correlationId,
        String sourceTopic,
        Instant createdAt,
        Instant updatedAt
) {
    public static AdminNotificationResponse from(NotificationRecord record) {
        return new AdminNotificationResponse(
                record.getId(),
                record.getEventId(),
                record.getEventType(),
                record.getCategory(),
                record.getChannel(),
                record.getCustomerUserId(),
                record.getStatus(),
                record.getAttempts(),
                record.getLastError(),
                record.getNextAttemptAt(),
                record.getSentAt(),
                record.getCorrelationId(),
                record.getSourceTopic(),
                record.getCreatedAt(),
                record.getUpdatedAt()
        );
    }
}
