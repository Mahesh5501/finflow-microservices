package com.finflow.notification.notification.channel;

import com.finflow.notification.common.Masking;
import com.finflow.notification.config.NotificationProperties;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.RecipientContact;
import com.finflow.notification.notification.domain.SmsOutboxEntry;
import com.finflow.notification.notification.persistence.RecipientContactRepository;
import com.finflow.notification.notification.persistence.SmsOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * SIMULATED SMS gateway: nothing leaves the service. Each "send" is recorded in {@code sms_outbox}
 * with the masked number only, and logged with the masked number.
 */
@Component
public class MockSmsProvider implements ChannelSender {

    private static final Logger log = LoggerFactory.getLogger(MockSmsProvider.class);

    private final NotificationProperties properties;
    private final RecipientContactRepository contacts;
    private final SmsOutboxRepository outbox;
    private final Clock clock;

    public MockSmsProvider(
            NotificationProperties properties,
            RecipientContactRepository contacts,
            SmsOutboxRepository outbox,
            Clock clock
    ) {
        this.properties = properties;
        this.contacts = contacts;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.SMS;
    }

    @Override
    public void send(NotificationRecord notification) throws DeliveryException {
        if (!properties.getSms().isEnabled()) {
            throw new DeliveryException("SMS channel is disabled");
        }
        if (properties.getSms().isForceFail()) {
            throw new DeliveryException("Forced SMS failure (notification.sms.force-fail=true)");
        }
        String phone = contacts.findById(notification.getCustomerUserId())
                .filter(RecipientContact::hasPhone)
                .map(RecipientContact::getPhone)
                .orElseThrow(() -> new DeliveryException("No phone number on file for recipient"));
        if (!outbox.findByNotificationId(notification.getId()).isEmpty()) {
            log.info("SIMULATED SMS already recorded notificationId={}, skipping duplicate", notification.getId());
            return;
        }
        String masked = Masking.phone(phone);
        String providerMessageId = "SIM-" + UUID.randomUUID();
        outbox.save(new SmsOutboxEntry(
                notification.getId(),
                notification.getCustomerUserId(),
                masked,
                notification.getSubject() + ": " + notification.getBody(),
                providerMessageId,
                clock.instant()
        ));
        log.info("SIMULATED SMS (not sent to any carrier) notificationId={} eventType={} to={} providerMessageId={}",
                notification.getId(), notification.getEventType(), masked, providerMessageId);
    }
}
