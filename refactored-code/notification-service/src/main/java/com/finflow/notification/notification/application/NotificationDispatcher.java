package com.finflow.notification.notification.application;

import com.finflow.notification.common.CorrelationId;
import com.finflow.notification.config.NotificationProperties;
import com.finflow.notification.notification.channel.ChannelSender;
import com.finflow.notification.notification.channel.DeliveryException;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.NotificationStatus;
import com.finflow.notification.notification.persistence.NotificationRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/**
 * Delivers PENDING/FAILED notifications: claim (optimistic lease) -> send outside any DB transaction ->
 * mark SENT, or FAILED with exponential backoff, or DEAD after {@code max-delivery-attempts}.
 */
@Service
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final NotificationRecordRepository repository;
    private final Map<NotificationChannel, ChannelSender> senders = new EnumMap<>(NotificationChannel.class);
    private final NotificationProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public NotificationDispatcher(
            NotificationRecordRepository repository,
            List<ChannelSender> channelSenders,
            NotificationProperties properties,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.repository = repository;
        for (ChannelSender sender : channelSenders) {
            senders.put(sender.channel(), sender);
        }
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    /** Never throws: delivery failures are recorded on the row, not propagated to the Kafka consumer. */
    public void dispatchQuietly(Long notificationId) {
        try {
            attemptDelivery(notificationId);
        } catch (RuntimeException ex) {
            log.warn("Dispatch error notificationId={} error={}", notificationId, ex.getClass().getSimpleName());
        }
    }

    /**
     * One delivery attempt. Returns the resulting status, or {@code null} when the row was not deliverable
     * or another dispatcher holds the claim.
     */
    public NotificationStatus attemptDelivery(Long notificationId) {
        NotificationRecord claimed = claim(notificationId);
        if (claimed == null) {
            return null;
        }
        String previousCorrelationId = CorrelationId.current();
        if (claimed.getCorrelationId() != null) {
            CorrelationId.put(claimed.getCorrelationId());
        }
        try {
            ChannelSender sender = senders.get(claimed.getChannel());
            if (sender == null) {
                return recordFailure(notificationId, "No sender for channel " + claimed.getChannel());
            }
            sender.send(claimed);
            return recordSuccess(notificationId);
        } catch (DeliveryException ex) {
            return recordFailure(notificationId, ex.getMessage());
        } catch (RuntimeException ex) {
            return recordFailure(notificationId, "Unexpected " + ex.getClass().getSimpleName());
        } finally {
            if (previousCorrelationId != null) {
                CorrelationId.put(previousCorrelationId);
            } else {
                CorrelationId.clear();
            }
        }
    }

    /** Picks up due PENDING/FAILED rows (including ones whose post-commit dispatch never ran). */
    public int retryDue() {
        List<Long> due = repository.findDueIds(
                EnumSet.of(NotificationStatus.PENDING, NotificationStatus.FAILED),
                clock.instant(),
                PageRequest.of(0, properties.getRetryBatchSize())
        );
        for (Long id : due) {
            dispatchQuietly(id);
        }
        return due.size();
    }

    long backoffSeconds(int attemptNumber) {
        long base = properties.getRetryBackoffSeconds();
        int exponent = Math.min(Math.max(attemptNumber - 1, 0), 20);
        long delay = base * (1L << exponent);
        return Math.min(delay, properties.getMaxBackoffSeconds());
    }

    private NotificationRecord claim(Long notificationId) {
        try {
            return transactionTemplate.execute(status -> {
                NotificationRecord record = repository.findById(notificationId).orElse(null);
                if (record == null || !record.isDeliverable()) {
                    return null;
                }
                Instant now = clock.instant();
                record.claim(now.plusSeconds(properties.getClaimLeaseSeconds()), now);
                return repository.saveAndFlush(record);
            });
        } catch (ObjectOptimisticLockingFailureException ex) {
            log.debug("Notification claimed by another dispatcher notificationId={}", notificationId);
            return null;
        }
    }

    private NotificationStatus recordSuccess(Long notificationId) {
        return transactionTemplate.execute(status -> {
            NotificationRecord record = repository.findById(notificationId).orElse(null);
            if (record == null) {
                return null;
            }
            if (record.isDeliverable()) {
                record.markSent(clock.instant());
                repository.save(record);
                log.info("Notification SENT notificationId={} channel={} eventType={}",
                        notificationId, record.getChannel(), record.getEventType());
            }
            return record.getStatus();
        });
    }

    private NotificationStatus recordFailure(Long notificationId, String error) {
        return transactionTemplate.execute(status -> {
            NotificationRecord record = repository.findById(notificationId).orElse(null);
            if (record == null) {
                return null;
            }
            if (!record.isDeliverable()) {
                return record.getStatus();
            }
            Instant now = clock.instant();
            int attemptNumber = record.getAttempts() + 1;
            record.markFailed(error, properties.getMaxDeliveryAttempts(),
                    now.plusSeconds(backoffSeconds(attemptNumber)), now);
            repository.save(record);
            if (record.getStatus() == NotificationStatus.DEAD) {
                log.warn("Notification DEAD notificationId={} channel={} attempts={} lastError={}",
                        notificationId, record.getChannel(), record.getAttempts(), error);
            } else {
                log.warn("Notification FAILED notificationId={} channel={} attempts={} nextAttemptAt={} error={}",
                        notificationId, record.getChannel(), record.getAttempts(), record.getNextAttemptAt(), error);
            }
            return record.getStatus();
        });
    }
}
