package com.finflow.notification.notification.application;

import com.finflow.notification.config.NotificationProperties;
import com.finflow.notification.event.EventEnvelope;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.ProcessedEvent;
import com.finflow.notification.notification.domain.RecipientContact;
import com.finflow.notification.notification.persistence.NotificationRecordRepository;
import com.finflow.notification.notification.persistence.ProcessedEventRepository;
import com.finflow.notification.notification.template.NotificationTemplate;
import com.finflow.notification.notification.template.RenderedMessage;
import com.finflow.notification.notification.template.TemplateRegistry;
import com.finflow.notification.notification.template.TemplateRenderer;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Idempotent consumer: {@code processed_events} insert + contact projection + notification rows commit in
 * one transaction. A redelivered event finds its processed marker and is skipped; a concurrent duplicate
 * fails on the primary key and rolls back, and the retry then takes the duplicate path.
 */
@Service
public class EventIngestionService {

    private static final Logger log = LoggerFactory.getLogger(EventIngestionService.class);

    private final ProcessedEventRepository processedEvents;
    private final NotificationRecordRepository notifications;
    private final TemplateRegistry registry;
    private final TemplateRenderer renderer;
    private final ContactService contactService;
    private final PreferenceService preferenceService;
    private final NotificationProperties properties;
    private final EntityManager entityManager;
    private final Clock clock;

    public EventIngestionService(
            ProcessedEventRepository processedEvents,
            NotificationRecordRepository notifications,
            TemplateRegistry registry,
            TemplateRenderer renderer,
            ContactService contactService,
            PreferenceService preferenceService,
            NotificationProperties properties,
            EntityManager entityManager,
            Clock clock
    ) {
        this.processedEvents = processedEvents;
        this.notifications = notifications;
        this.registry = registry;
        this.renderer = renderer;
        this.contactService = contactService;
        this.preferenceService = preferenceService;
        this.properties = properties;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Transactional
    public IngestionResult ingest(EventEnvelope envelope, String topic) {
        String consumer = properties.getConsumerName();
        if (processedEvents.existsByEventIdAndConsumer(envelope.eventId(), consumer)) {
            log.info("Duplicate event skipped eventId={} eventType={}", envelope.eventId(), envelope.eventType());
            return IngestionResult.duplicate();
        }
        Instant now = clock.instant();
        entityManager.persist(new ProcessedEvent(envelope.eventId(), consumer, envelope.eventType(), topic, now));
        entityManager.flush();

        contactService.applyIdentityEvent(envelope);

        Optional<NotificationTemplate> found = registry.find(envelope.eventType(), envelope.versionOrDefault());
        if (found.isEmpty()) {
            log.debug("Unknown event type/version acknowledged eventType={} version={} eventId={}",
                    envelope.eventType(), envelope.versionOrDefault(), envelope.eventId());
            return IngestionResult.ignored();
        }
        NotificationTemplate template = found.get();
        if (template.isInternal()) {
            log.debug("Internal event marked processed eventType={} eventId={}",
                    envelope.eventType(), envelope.eventId());
            return IngestionResult.ignored();
        }
        Long userId = envelope.customerUserId();
        if (userId == null) {
            log.debug("Event without customerUserId skipped eventType={} eventId={}",
                    envelope.eventType(), envelope.eventId());
            return IngestionResult.ignored();
        }

        RecipientContact contact = contactService.find(userId).orElse(null);
        Set<NotificationChannel> channels = preferenceService.resolveChannels(userId, template, contact);
        RenderedMessage message = renderer.render(template, envelope.payloadOrEmpty());

        List<Long> dispatchIds = new ArrayList<>();
        for (NotificationChannel channel : channels) {
            InboxCommand command = new InboxCommand(
                    envelope.eventId(),
                    envelope.eventType(),
                    template.category(),
                    channel,
                    userId,
                    message.subject(),
                    message.body(),
                    envelope.correlationId(),
                    topic
            );
            Long id = create(command, now);
            if (id != null && channel != NotificationChannel.IN_APP) {
                dispatchIds.add(id);
            }
        }
        log.info("Event processed eventId={} eventType={} userId={} channels={}",
                envelope.eventId(), envelope.eventType(), userId, channels);
        return IngestionResult.notified(dispatchIds);
    }

    private Long create(InboxCommand command, Instant now) {
        if (notifications.existsByDedupeKey(command.dedupeKey())) {
            log.info("Notification already exists dedupeKey={}", command.dedupeKey());
            return null;
        }
        NotificationRecord record = new NotificationRecord(
                command.eventId(),
                command.eventType(),
                command.category(),
                command.channel(),
                command.customerUserId(),
                command.subject(),
                command.body(),
                command.correlationId(),
                command.sourceTopic(),
                now
        );
        return notifications.save(record).getId();
    }
}
