package com.finflow.notification.notification.channel;

import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import org.springframework.stereotype.Component;

/** IN_APP notifications are delivered by being stored; the inbox API reads them directly. */
@Component
public class InAppChannelSender implements ChannelSender {

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.IN_APP;
    }

    @Override
    public void send(NotificationRecord notification) {
        // Stored row is the delivery.
    }
}
