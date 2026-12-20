package com.finflow.notification.notification.channel;

import com.finflow.notification.common.Masking;
import com.finflow.notification.config.NotificationProperties;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.RecipientContact;
import com.finflow.notification.notification.persistence.RecipientContactRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** EMAIL via JavaMailSender (MailHog in compose, real SMTP via MAIL_* env). */
@Component
public class EmailChannelSender implements ChannelSender {

    private static final Logger log = LoggerFactory.getLogger(EmailChannelSender.class);

    private final NotificationProperties properties;
    private final RecipientContactRepository contacts;
    private final ObjectProvider<JavaMailSender> mailSender;

    public EmailChannelSender(
            NotificationProperties properties,
            RecipientContactRepository contacts,
            ObjectProvider<JavaMailSender> mailSender
    ) {
        this.properties = properties;
        this.contacts = contacts;
        this.mailSender = mailSender;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public void send(NotificationRecord notification) throws DeliveryException {
        NotificationProperties.Email config = properties.getEmail();
        if (!config.isEnabled()) {
            throw new DeliveryException("EMAIL channel is disabled");
        }
        if (config.isForceFail()) {
            throw new DeliveryException("Forced EMAIL failure (notification.email.force-fail=true)");
        }
        String to = contacts.findById(notification.getCustomerUserId())
                .filter(RecipientContact::hasEmail)
                .map(RecipientContact::getEmail)
                .orElseThrow(() -> new DeliveryException("No email address on file for recipient"));
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            throw new DeliveryException("JavaMailSender not configured (spring.mail.host)");
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(config.getFrom());
            message.setTo(to);
            message.setSubject(notification.getSubject());
            message.setText(notification.getBody());
            sender.send(message);
            log.info("EMAIL sent notificationId={} eventType={} to={}",
                    notification.getId(), notification.getEventType(), Masking.email(to));
        } catch (MailException ex) {
            throw new DeliveryException("SMTP send failed: " + ex.getClass().getSimpleName(), ex);
        }
    }
}
