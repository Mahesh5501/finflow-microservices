package com.finflow.notification.notification.dto;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationRecord;

import java.time.Instant;

/** In-app inbox item. */
public record NotificationResponse(
        Long id,
        String eventType,
        NotificationCategory category,
        String subject,
        String body,
        boolean unread,
        Instant readAt,
        Instant createdAt
) {
    public static NotificationResponse from(NotificationRecord record) {
        return new NotificationResponse(
                record.getId(),
                record.getEventType(),
                record.getCategory(),
                record.getSubject(),
                record.getBody(),
                record.isUnread(),
                record.getReadAt(),
                record.getCreatedAt()
        );
    }
}
