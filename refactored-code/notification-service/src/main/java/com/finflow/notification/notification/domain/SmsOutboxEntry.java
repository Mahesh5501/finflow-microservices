package com.finflow.notification.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** SIMULATED SMS record written by MockSmsProvider. Only the masked number is stored. */
@Entity
@Table(name = "sms_outbox")
public class SmsOutboxEntry {

    public static final String PROVIDER = "MOCK_SMS";
    public static final String STATUS_SIMULATED = "SIMULATED_SENT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "notification_id", nullable = false)
    private Long notificationId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "phone_masked", nullable = false, length = 20)
    private String phoneMasked;

    @Column(nullable = false, length = 500)
    private String message;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(name = "provider_message_id", nullable = false, length = 64)
    private String providerMessageId;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SmsOutboxEntry() {
    }

    public SmsOutboxEntry(
            Long notificationId,
            Long customerUserId,
            String phoneMasked,
            String message,
            String providerMessageId,
            Instant now
    ) {
        this.notificationId = notificationId;
        this.customerUserId = customerUserId;
        this.phoneMasked = phoneMasked.length() > 20 ? phoneMasked.substring(phoneMasked.length() - 20) : phoneMasked;
        this.message = message.length() > 500 ? message.substring(0, 500) : message;
        this.provider = PROVIDER;
        this.providerMessageId = providerMessageId;
        this.status = STATUS_SIMULATED;
        this.createdAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getNotificationId() {
        return notificationId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public String getPhoneMasked() {
        return phoneMasked;
    }

    public String getMessage() {
        return message;
    }

    public String getProvider() {
        return provider;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public String getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
