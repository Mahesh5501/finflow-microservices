package com.finflow.notification.notification.template;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;

import java.util.Set;

/**
 * Mapping eventType -> (category, channels, subject template, body template).
 * An internal template (no channels) marks a known, non-customer-facing event: processed but not notified.
 */
public record NotificationTemplate(
        String eventType,
        int maxSupportedVersion,
        NotificationCategory category,
        Set<NotificationChannel> channels,
        String subjectTemplate,
        String bodyTemplate
) {

    public NotificationTemplate {
        channels = Set.copyOf(channels);
    }

    public boolean isInternal() {
        return channels.isEmpty();
    }

    public boolean supports(int version) {
        return version >= 1 && version <= maxSupportedVersion;
    }
}
