package com.finflow.notification.it;

import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.NotificationStatus;
import com.finflow.notification.notification.persistence.NotificationRecordRepository;
import com.finflow.notification.notification.persistence.ProcessedEventRepository;
import com.finflow.notification.notification.persistence.RecipientContactRepository;
import com.finflow.notification.notification.persistence.SmsOutboxRepository;
import com.finflow.notification.support.TestEvents;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Real MySQL (Flyway) + Kafka: the same event delivered twice (producer retry / consumer redelivery)
 * yields exactly one notification per channel and one SMTP send.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.consumer.group-id=notification-it",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "notification.kafka-enabled=true",
        "notification.email.enabled=true",
        "notification.sms.enabled=true",
        "notification.retry-poll-ms=3600000",
        "notification.dlt.initial-backoff-ms=100"
})
class NotificationKafkaRedeliveryIT {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4").withDatabaseName("notification");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.1");

    @MockitoBean
    private JavaMailSender mailSender;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private NotificationRecordRepository notifications;

    @Autowired
    private ProcessedEventRepository processedEvents;

    @Autowired
    private RecipientContactRepository contacts;

    @Autowired
    private SmsOutboxRepository smsOutbox;

    @Test
    void duplicateDeliveryProducesOneNotificationPerChannel() throws Exception {
        long userId = 9001L;
        kafkaTemplate.send(record("identity.events", String.valueOf(userId),
                TestEvents.json(TestEvents.registered(userId, "it.user@example.com", "+919000009001")))).get();
        await().atMost(Duration.ofSeconds(60)).until(() -> contacts.findById(userId).isPresent());

        String eventId = UUID.randomUUID().toString();
        String payload = TestEvents.json(TestEvents.transactionPosted(eventId, userId));
        kafkaTemplate.send(record("banking.events", "ACC-1", payload)).get();
        kafkaTemplate.send(record("banking.events", "ACC-1", payload)).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            List<NotificationRecord> rows = notifications.findByEventId(eventId);
            assertThat(rows).hasSize(3);
            assertThat(rows).filteredOn(r -> r.getChannel() != NotificationChannel.IN_APP)
                    .allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(NotificationStatus.SENT));
        });
        // Give the second copy time to be consumed before asserting nothing more appeared.
        Thread.sleep(3000);

        List<NotificationRecord> rows = notifications.findByEventId(eventId);
        Map<NotificationChannel, Long> perChannel = rows.stream()
                .collect(Collectors.groupingBy(NotificationRecord::getChannel, Collectors.counting()));
        assertThat(perChannel).containsOnly(
                Map.entry(NotificationChannel.EMAIL, 1L),
                Map.entry(NotificationChannel.SMS, 1L),
                Map.entry(NotificationChannel.IN_APP, 1L));
        assertThat(processedEvents.existsByEventIdAndConsumer(eventId, "notification-service")).isTrue();

        Long smsId = rows.stream().filter(r -> r.getChannel() == NotificationChannel.SMS)
                .map(NotificationRecord::getId).findFirst().orElseThrow();
        assertThat(smsOutbox.findByNotificationId(smsId)).singleElement()
                .satisfies(sms -> assertThat(sms.getPhoneMasked()).isEqualTo("********9001"));
        // One welcome email + one transaction email; the duplicate produced no extra send.
        verify(mailSender, times(2)).send(any(SimpleMailMessage.class));
    }

    @Test
    void malformedEnvelopeGoesToDeadLetterTopic() {
        kafkaTemplate.send(record("commerce.events", "bad", "{not-json"));

        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-reader-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(
                props, new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            consumer.subscribe(List.of("commerce.events.DLT"));
            ConsumerRecord<String, String> dead =
                    KafkaTestUtils.getSingleRecord(consumer, "commerce.events.DLT", Duration.ofSeconds(60));
            assertThat(dead.value()).isEqualTo("{not-json");
        }
    }

    private static ProducerRecord<String, String> record(String topic, String key, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, value);
        record.headers().add("X-Correlation-Id", ("it-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
