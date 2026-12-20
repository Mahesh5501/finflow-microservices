package com.finflow.notification.notification.dto;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;

public record PreferenceItem(
        NotificationChannel channel,
        NotificationCategory category,
        boolean enabled,
        boolean mandatory
) {
}
