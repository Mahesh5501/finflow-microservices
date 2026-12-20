package com.finflow.notification.notification.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retry/backoff scheduler: delivers due PENDING and FAILED notifications. Notification failure never
 * touches money or orders.
 */
@Component
public class NotificationRetryJob {

    private static final Logger log = LoggerFactory.getLogger(NotificationRetryJob.class);

    private final NotificationDispatcher dispatcher;

    public NotificationRetryJob(NotificationDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Scheduled(fixedDelayString = "${notification.retry-poll-ms:15000}")
    public void retryDue() {
        int attempted = dispatcher.retryDue();
        if (attempted > 0) {
            log.info("Notification retry job attempted {} delivery(ies)", attempted);
        }
    }
}
