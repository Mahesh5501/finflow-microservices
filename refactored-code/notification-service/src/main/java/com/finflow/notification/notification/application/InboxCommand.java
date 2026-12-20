package com.finflow.notification.notification.application;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;

/**
 * Internal command to create one notification row for one channel.
 */
public record InboxCommand(
        String eventId,
        String eventType,
        NotificationCategory category,
        NotificationChannel channel,
        Long customerUserId,
        String subject,
        String body,
        String correlationId,
        String sourceTopic
) {

    public String dedupeKey() {
        return NotificationRecord.dedupeKey(eventId, channel);
    }
}
