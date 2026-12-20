package com.finflow.notification.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Local projection of customer contact data, fed by identity.events. */
@Entity
@Table(name = "recipient_contacts")
public class RecipientContact {

    @Id
    @Column(name = "customer_user_id")
    private Long customerUserId;

    @Column(length = 254)
    private String email;

    @Column(length = 20)
    private String phone;

    @Column(name = "full_name", length = 150)
    private String fullName;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RecipientContact() {
    }

    public RecipientContact(Long customerUserId, Instant now) {
        this.customerUserId = customerUserId;
        this.updatedAt = now;
    }

    /** Non-null arguments overwrite; null keeps the existing value. */
    public void update(String email, String phone, String fullName, Instant now) {
        if (email != null && !email.isBlank()) {
            this.email = email.trim();
        }
        if (phone != null && !phone.isBlank()) {
            this.phone = phone.trim();
        }
        if (fullName != null && !fullName.isBlank()) {
            this.fullName = fullName.trim().length() > 150 ? fullName.trim().substring(0, 150) : fullName.trim();
        }
        this.updatedAt = now;
    }

    public boolean hasEmail() {
        return email != null && !email.isBlank();
    }

    public boolean hasPhone() {
        return phone != null && !phone.isBlank();
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getFullName() {
        return fullName;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
