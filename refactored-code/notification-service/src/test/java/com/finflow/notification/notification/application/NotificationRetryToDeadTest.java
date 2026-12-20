package com.finflow.notification.notification.application;

import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.NotificationStatus;
import com.finflow.notification.notification.dto.AdminNotificationResponse;
import com.finflow.notification.notification.persistence.NotificationRecordRepository;
import com.finflow.notification.support.TestEvents;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "notification.sms.force-fail=true",
        "notification.max-delivery-attempts=3"
})
class NotificationRetryToDeadTest {

    @Autowired
    private EventIngestionService ingestionService;

    @Autowired
    private NotificationDispatcher dispatcher;

    @Autowired
    private AdminNotificationService adminService;

    @Autowired
    private NotificationRecordRepository notifications;

    @Test
    void failingChannelGoesFailedThenDeadAndAdminCanRequeue() {
        ingestionService.ingest(TestEvents.registered(601L, "retry@example.com", "+919000000601"), "identity.events");
        String eventId = UUID.randomUUID().toString();
        ingestionService.ingest(TestEvents.transactionPosted(eventId, 601L), "banking.events");
        Long smsId = notifications.findByEventId(eventId).stream()
                .filter(n -> n.getChannel() == NotificationChannel.SMS)
                .map(NotificationRecord::getId)
                .findFirst()
                .orElseThrow();

        assertThat(dispatcher.attemptDelivery(smsId)).isEqualTo(NotificationStatus.FAILED);
        NotificationRecord afterFirst = notifications.findById(smsId).orElseThrow();
        assertThat(afterFirst.getAttempts()).isEqualTo(1);
        assertThat(afterFirst.getNextAttemptAt()).isNotNull();
        assertThat(afterFirst.getLastError()).contains("Forced SMS failure");

        assertThat(dispatcher.attemptDelivery(smsId)).isEqualTo(NotificationStatus.FAILED);
        assertThat(dispatcher.attemptDelivery(smsId)).isEqualTo(NotificationStatus.DEAD);

        NotificationRecord dead = notifications.findById(smsId).orElseThrow();
        assertThat(dead.getAttempts()).isEqualTo(3);
        assertThat(dead.getNextAttemptAt()).isNull();
        assertThat(dispatcher.attemptDelivery(smsId)).isNull();

        AdminNotificationResponse retried = adminService.retry(smsId, 1L);
        assertThat(retried.status()).isEqualTo(NotificationStatus.FAILED);
        assertThat(retried.attempts()).isEqualTo(1);
    }

    @Test
    void backoffIsExponentialAndCapped() {
        assertThat(dispatcher.backoffSeconds(1)).isEqualTo(1);
        assertThat(dispatcher.backoffSeconds(2)).isEqualTo(2);
        assertThat(dispatcher.backoffSeconds(3)).isEqualTo(4);
        assertThat(dispatcher.backoffSeconds(10)).isEqualTo(5);
    }
}
