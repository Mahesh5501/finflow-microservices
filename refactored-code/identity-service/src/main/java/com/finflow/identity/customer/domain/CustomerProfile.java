package com.finflow.identity.customer.domain;

import com.finflow.identity.exception.ApiException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Customer profile (1:1 with a CUSTOMER user). The tax id (PAN-like) is never stored in clear:
 * only an HMAC hash (duplicate detection) and its last 4 characters (display).
 */
@Getter
@Entity
@Table(name = "customer_profile", uniqueConstraints = @UniqueConstraint(name = "uk_customer_profile_user", columnNames = "user_id"))
public class CustomerProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "customer_id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "full_name", length = 150)
    private String fullName;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "address_line1", length = 200)
    private String addressLine1;

    @Column(name = "address_line2", length = 200)
    private String addressLine2;

    @Column(name = "city", length = 100)
    private String city;

    @Column(name = "state", length = 100)
    private String state;

    @Column(name = "postal_code", length = 20)
    private String postalCode;

    @Column(name = "country", length = 2)
    private String country;

    @Column(name = "tax_id_hash", length = 64)
    private String taxIdHash;

    @Column(name = "tax_id_last4", length = 4)
    private String taxIdLast4;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 20)
    private CustomerStatus status;

    @Column(name = "status_reason", length = 255)
    private String statusReason;

    @Column(name = "status_changed_at")
    private Instant statusChangedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "kyc_status", nullable = false, length = 20)
    private KycStatus kycStatus;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected CustomerProfile() {
    }

    public CustomerProfile(Long userId, String fullName) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        this.userId = userId;
        this.fullName = fullName;
        this.country = "IN";
        this.status = CustomerStatus.PENDING_KYC;
        this.kycStatus = KycStatus.NOT_SUBMITTED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateDetails(String fullName, LocalDate dateOfBirth, String phone, String addressLine1, String addressLine2,
                              String city, String state, String postalCode, String country) {
        requireNotClosed();
        this.fullName = fullName;
        this.dateOfBirth = dateOfBirth;
        this.phone = phone;
        this.addressLine1 = addressLine1;
        this.addressLine2 = addressLine2;
        this.city = city;
        this.state = state;
        this.postalCode = postalCode;
        this.country = country == null ? "IN" : country;
        touch();
    }

    public void updateTaxId(String taxIdHash, String taxIdLast4) {
        requireNotClosed();
        if (kycStatus == KycStatus.APPROVED && this.taxIdHash != null && !this.taxIdHash.equals(taxIdHash)) {
            throw ApiException.conflict("TAX_ID_LOCKED", "Tax id cannot be changed after KYC approval");
        }
        this.taxIdHash = taxIdHash;
        this.taxIdLast4 = taxIdLast4;
        touch();
    }

    /**
     * Validated status transition.
     * @return previous status
     */
    public CustomerStatus transitionTo(CustomerStatus target, String reason) {
        if (!status.canTransitionTo(target)) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION",
                    "Customer status cannot change from " + status + " to " + target);
        }
        if (target == CustomerStatus.ACTIVE && kycStatus != KycStatus.APPROVED) {
            throw ApiException.conflict("KYC_NOT_APPROVED", "Customer can become ACTIVE only after KYC approval");
        }
        CustomerStatus previous = status;
        this.status = target;
        this.statusReason = reason;
        this.statusChangedAt = Instant.now();
        touch();
        return previous;
    }

    public void markKycPendingReview() {
        requireNotClosed();
        this.kycStatus = KycStatus.PENDING_REVIEW;
        touch();
    }

    public void markKycApproved() {
        this.kycStatus = KycStatus.APPROVED;
        touch();
    }

    public void markKycRejected() {
        this.kycStatus = KycStatus.REJECTED;
        touch();
    }

    public boolean isClosed() {
        return status == CustomerStatus.CLOSED;
    }

    private void requireNotClosed() {
        if (isClosed()) {
            throw ApiException.conflict("CUSTOMER_CLOSED", "Customer profile is closed");
        }
    }

    private void touch() {
        this.updatedAt = Instant.now();
    }
}
