package com.finflow.notification.notification.application;

import com.finflow.notification.config.NotificationProperties;
import com.finflow.notification.exception.ApiException;
import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationPreference;
import com.finflow.notification.notification.domain.RecipientContact;
import com.finflow.notification.notification.dto.PreferenceItem;
import com.finflow.notification.notification.dto.PreferenceUpdate;
import com.finflow.notification.notification.dto.PreferencesResponse;
import com.finflow.notification.notification.persistence.NotificationPreferenceRepository;
import com.finflow.notification.notification.template.NotificationTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Per-user channel/category opt-outs. SECURITY and TRANSACTION categories are mandatory: opt-outs are
 * rejected on write and ignored on delivery.
 */
@Service
public class PreferenceService {

    private final NotificationPreferenceRepository repository;
    private final NotificationProperties properties;
    private final AuditService auditService;
    private final Clock clock;

    public PreferenceService(
            NotificationPreferenceRepository repository,
            NotificationProperties properties,
            AuditService auditService,
            Clock clock
    ) {
        this.repository = repository;
        this.properties = properties;
        this.auditService = auditService;
        this.clock = clock;
    }

    /** One opted-out (channel, category) pair. */
    public record OptOut(NotificationChannel channel, NotificationCategory category) {
    }

    @Transactional(readOnly = true)
    public Set<NotificationChannel> resolveChannels(
            Long userId,
            NotificationTemplate template,
            RecipientContact contact
    ) {
        Set<OptOut> optOuts = repository.findByCustomerUserIdAndCategory(userId, template.category()).stream()
                .filter(p -> !p.isEnabled())
                .map(p -> new OptOut(p.getChannel(), p.getCategory()))
                .collect(Collectors.toSet());
        return planChannels(
                template.channels(),
                template.category(),
                optOuts,
                contact,
                properties.getEmail().isEnabled(),
                properties.getSms().isEnabled()
        );
    }

    /**
     * Pure channel planning:
     * <ul>
     *   <li>mandatory categories ignore opt-outs;</li>
     *   <li>an opted-out channel is dropped without fallback;</li>
     *   <li>EMAIL/SMS without contact data or with the channel disabled fall back to IN_APP.</li>
     * </ul>
     */
    public static Set<NotificationChannel> planChannels(
            Set<NotificationChannel> templateChannels,
            NotificationCategory category,
            Set<OptOut> optOuts,
            RecipientContact contact,
            boolean emailEnabled,
            boolean smsEnabled
    ) {
        Set<NotificationChannel> result = EnumSet.noneOf(NotificationChannel.class);
        boolean fallbackToInApp = false;
        for (NotificationChannel channel : templateChannels) {
            if (!category.isMandatory() && optOuts.contains(new OptOut(channel, category))) {
                continue;
            }
            switch (channel) {
                case EMAIL -> {
                    if (emailEnabled && contact != null && contact.hasEmail()) {
                        result.add(channel);
                    } else {
                        fallbackToInApp = true;
                    }
                }
                case SMS -> {
                    if (smsEnabled && contact != null && contact.hasPhone()) {
                        result.add(channel);
                    } else {
                        fallbackToInApp = true;
                    }
                }
                case IN_APP -> result.add(channel);
            }
        }
        boolean inAppOptedOut = !category.isMandatory()
                && optOuts.contains(new OptOut(NotificationChannel.IN_APP, category));
        if (fallbackToInApp && !inAppOptedOut) {
            result.add(NotificationChannel.IN_APP);
        }
        return result;
    }

    @Transactional(readOnly = true)
    public PreferencesResponse get(Long userId) {
        return toResponse(userId, repository.findByCustomerUserId(userId));
    }

    @Transactional
    public PreferencesResponse update(Long userId, List<PreferenceUpdate> updates) {
        for (PreferenceUpdate update : updates) {
            if (update.category().isMandatory() && !update.enabled()) {
                throw ApiException.badRequest(
                        "MANDATORY_ALERT",
                        update.category() + " alerts are mandatory and cannot be disabled");
            }
        }
        for (PreferenceUpdate update : updates) {
            NotificationPreference preference = repository
                    .findByCustomerUserIdAndChannelAndCategory(userId, update.channel(), update.category())
                    .orElseGet(() -> new NotificationPreference(
                            userId, update.channel(), update.category(), update.enabled(), clock.instant()));
            preference.setEnabled(update.enabled(), clock.instant());
            repository.save(preference);
        }
        auditService.record(userId, "PREFERENCES_UPDATED", "notification-preferences:" + userId, "SUCCESS");
        return toResponse(userId, repository.findByCustomerUserId(userId));
    }

    private static PreferencesResponse toResponse(Long userId, List<NotificationPreference> stored) {
        Set<OptOut> optOuts = stored.stream()
                .filter(p -> !p.isEnabled())
                .map(p -> new OptOut(p.getChannel(), p.getCategory()))
                .collect(Collectors.toSet());
        List<PreferenceItem> items = new ArrayList<>();
        for (NotificationCategory category : NotificationCategory.values()) {
            for (NotificationChannel channel : NotificationChannel.values()) {
                boolean enabled = category.isMandatory() || !optOuts.contains(new OptOut(channel, category));
                items.add(new PreferenceItem(channel, category, enabled, category.isMandatory()));
            }
        }
        return new PreferencesResponse(userId, items);
    }
}
