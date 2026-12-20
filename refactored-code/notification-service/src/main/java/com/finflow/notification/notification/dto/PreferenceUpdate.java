package com.finflow.notification.notification.dto;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;
import jakarta.validation.constraints.NotNull;

public record PreferenceUpdate(
        @NotNull NotificationChannel channel,
        @NotNull NotificationCategory category,
        @NotNull Boolean enabled
) {
}
