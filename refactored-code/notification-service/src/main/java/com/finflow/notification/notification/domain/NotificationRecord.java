package com.finflow.notification.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * One notification for one channel. {@code dedupe_key = eventId:channel} is unique, so a redelivered
 * event can never produce a second row for the same channel.
 */
@Entity
@Table(name = "notifications")
public class NotificationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 80)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private NotificationCategory category;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    private NotificationChannel channel;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "dedupe_key", nullable = false, unique = true, length = 120)
    private String dedupeKey;

    @Column(nullable = false, length = 200)
    private String subject;

    @Column(nullable = false, length = 2000)
    private String body;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    private NotificationStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "source_topic", length = 64)
    private String sourceTopic;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected NotificationRecord() {
    }

    public NotificationRecord(
            String eventId,
            String eventType,
            NotificationCategory category,
            NotificationChannel channel,
            Long customerUserId,
            String subject,
            String body,
            String correlationId,
            String sourceTopic,
            Instant now
    ) {
        Instant created = now.truncatedTo(ChronoUnit.MILLIS);
        this.eventId = eventId;
        this.eventType = eventType;
        this.category = category;
        this.channel = channel;
        this.customerUserId = customerUserId;
        this.dedupeKey = dedupeKey(eventId, channel);
        this.subject = truncate(subject, 200);
        this.body = truncate(body, 2000);
        this.correlationId = correlationId;
        this.sourceTopic = sourceTopic;
        this.attempts = 0;
        this.createdAt = created;
        this.updatedAt = created;
        if (channel == NotificationChannel.IN_APP) {
            this.status = NotificationStatus.SENT;
            this.sentAt = created;
        } else {
            this.status = NotificationStatus.PENDING;
            this.nextAttemptAt = created;
        }
    }

    public static String dedupeKey(String eventId, NotificationChannel channel) {
        return eventId + ":" + channel.name();
    }

    public boolean isDeliverable() {
        return status == NotificationStatus.PENDING || status == NotificationStatus.FAILED;
    }

    /** Reserves the row for one dispatcher; the @Version bump makes concurrent claims fail. */
    public void claim(Instant leaseUntil, Instant now) {
        this.nextAttemptAt = leaseUntil;
        this.updatedAt = now;
    }

    public void markSent(Instant now) {
        this.attempts = this.attempts + 1;
        this.status = NotificationStatus.SENT;
        this.sentAt = now;
        this.nextAttemptAt = null;
        this.lastError = null;
        this.updatedAt = now;
    }

    /**
     * Records a failed attempt. Moves to DEAD once {@code maxAttempts} is reached, otherwise FAILED with
     * {@code nextAttemptAt}.
     */
    public void markFailed(String error, int maxAttempts, Instant nextAttemptAt, Instant now) {
        this.attempts = this.attempts + 1;
        this.lastError = truncate(error, 500);
        this.updatedAt = now;
        if (this.attempts >= maxAttempts) {
            this.status = NotificationStatus.DEAD;
            this.nextAttemptAt = null;
        } else {
            this.status = NotificationStatus.FAILED;
            this.nextAttemptAt = nextAttemptAt;
        }
    }

    /** Admin retry: DEAD -> PENDING with a fresh attempt budget. */
    public void resetForRetry(Instant now) {
        if (status != NotificationStatus.DEAD) {
            throw new IllegalStateException("Only DEAD notifications can be retried");
        }
        this.status = NotificationStatus.PENDING;
        this.attempts = 0;
        this.nextAttemptAt = now;
        this.updatedAt = now;
    }

    public void markRead(Instant when) {
        if (this.readAt == null) {
            this.readAt = when;
            this.updatedAt = when;
        }
    }

    public boolean isUnread() {
        return readAt == null;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    public Long getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public NotificationCategory getCategory() {
        return category;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getSourceTopic() {
        return sourceTopic;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
