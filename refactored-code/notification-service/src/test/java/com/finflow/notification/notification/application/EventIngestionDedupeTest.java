package com.finflow.notification.notification.application;

import com.finflow.notification.event.EventEnvelope;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.NotificationStatus;
import com.finflow.notification.notification.persistence.NotificationRecordRepository;
import com.finflow.notification.notification.persistence.ProcessedEventRepository;
import com.finflow.notification.notification.persistence.RecipientContactRepository;
import com.finflow.notification.support.TestEvents;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "notification.email.enabled=true")
class EventIngestionDedupeTest {

    @Autowired
    private EventIngestionService ingestionService;

    @Autowired
    private NotificationRecordRepository notifications;

    @Autowired
    private ProcessedEventRepository processedEvents;

    @Autowired
    private RecipientContactRepository contacts;

    @Test
    void sameEventTwiceCreatesOneNotificationPerChannel() {
        ingestionService.ingest(TestEvents.registered(501L, "dedupe@example.com", "+919000000501"), "identity.events");
        String eventId = UUID.randomUUID().toString();
        EventEnvelope event = TestEvents.transactionPosted(eventId, 501L);

        IngestionResult first = ingestionService.ingest(event, "banking.events");
        IngestionResult second = ingestionService.ingest(event, "banking.events");

        assertThat(first.outcome()).isEqualTo(IngestionResult.Outcome.NOTIFIED);
        assertThat(first.dispatchIds()).hasSize(2);
        assertThat(second.outcome()).isEqualTo(IngestionResult.Outcome.DUPLICATE);

        List<NotificationRecord> rows = notifications.findByEventId(eventId);
        Map<NotificationChannel, Long> perChannel = rows.stream()
                .collect(Collectors.groupingBy(NotificationRecord::getChannel, Collectors.counting()));
        assertThat(perChannel).containsOnly(
                Map.entry(NotificationChannel.EMAIL, 1L),
                Map.entry(NotificationChannel.SMS, 1L),
                Map.entry(NotificationChannel.IN_APP, 1L));
        assertThat(rows).extracting(NotificationRecord::getDedupeKey)
                .containsExactlyInAnyOrder(eventId + ":EMAIL", eventId + ":SMS", eventId + ":IN_APP");
        assertThat(processedEvents.existsByEventIdAndConsumer(eventId, "notification-service")).isTrue();
    }

    @Test
    void registeredEventPopulatesContactAndSendsWelcome() {
        EventEnvelope registered = TestEvents.registered(502L, "welcome@example.com", "+919000000502");

        ingestionService.ingest(registered, "identity.events");

        assertThat(contacts.findById(502L)).hasValueSatisfying(c -> {
            assertThat(c.getEmail()).isEqualTo("welcome@example.com");
            assertThat(c.hasPhone()).isTrue();
        });
        assertThat(notifications.findByEventId(registered.eventId()))
                .extracting(NotificationRecord::getChannel)
                .containsExactlyInAnyOrder(NotificationChannel.EMAIL, NotificationChannel.IN_APP);
    }

    @Test
    void noContactFallsBackToInAppOnly() {
        String eventId = UUID.randomUUID().toString();

        ingestionService.ingest(TestEvents.transactionPosted(eventId, 503L), "banking.events");

        List<NotificationRecord> rows = notifications.findByEventId(eventId);
        assertThat(rows).singleElement().satisfies(r -> {
            assertThat(r.getChannel()).isEqualTo(NotificationChannel.IN_APP);
            assertThat(r.getStatus()).isEqualTo(NotificationStatus.SENT);
        });
    }

    @Test
    void unknownTypeAndInternalSagaEventsAreMarkedProcessedWithoutNotifications() {
        EventEnvelope unknown = TestEvents.envelope(UUID.randomUUID().toString(), "banking.brand-new", 504L, Map.of());
        EventEnvelope internal = TestEvents.envelope(UUID.randomUUID().toString(),
                "banking.wallet-load.completed", 504L, Map.of("sagaId", "S-1"));

        assertThat(ingestionService.ingest(unknown, "banking.events").outcome())
                .isEqualTo(IngestionResult.Outcome.IGNORED);
        assertThat(ingestionService.ingest(internal, "banking.events").outcome())
                .isEqualTo(IngestionResult.Outcome.IGNORED);

        assertThat(notifications.findByEventId(unknown.eventId())).isEmpty();
        assertThat(notifications.findByEventId(internal.eventId())).isEmpty();
        assertThat(processedEvents.existsByEventIdAndConsumer(unknown.eventId(), "notification-service")).isTrue();
        assertThat(ingestionService.ingest(unknown, "banking.events").outcome())
                .isEqualTo(IngestionResult.Outcome.DUPLICATE);
    }

    @Test
    void eventWithoutRecipientIsSkipped() {
        EventEnvelope event = TestEvents.envelope(UUID.randomUUID().toString(), "banking.low-balance", null,
                Map.of("accountId", "ACC-1", "availableBalance", 10, "minimumBalance", 1000));

        assertThat(ingestionService.ingest(event, "banking.events").outcome())
                .isEqualTo(IngestionResult.Outcome.IGNORED);
        assertThat(notifications.findByEventId(event.eventId())).isEmpty();
    }
}
