package com.finflow.notification.notification.channel;

import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;

/** Outbound delivery port, one implementation per {@link NotificationChannel}. */
public interface ChannelSender {

    NotificationChannel channel();

    void send(NotificationRecord notification) throws DeliveryException;
}
