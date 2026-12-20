package com.finflow.credit.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Local projection of identity customer status + KYC state, fed by {@code identity.events}. */
@Entity
@Table(name = "customer_status")
public class CustomerStatus {

    public static final String KYC_NONE = "NONE";
    public static final String KYC_SUBMITTED = "SUBMITTED";
    public static final String KYC_APPROVED = "APPROVED";
    public static final String KYC_REJECTED = "REJECTED";

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "kyc_status", nullable = false, length = 32)
    private String kycStatus;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerStatus() {
    }

    public CustomerStatus(Long userId, String status, String kycStatus, Instant updatedAt) {
        this.userId = userId;
        this.status = status;
        this.kycStatus = kycStatus;
        this.updatedAt = updatedAt;
    }

    public void updateStatus(String status, Instant now) {
        this.status = status;
        this.updatedAt = now;
    }

    public void updateKyc(String kycStatus, Instant now) {
        this.kycStatus = kycStatus;
        this.updatedAt = now;
    }

    public Long getUserId() {
        return userId;
    }

    public String getStatus() {
        return status;
    }

    public String getKycStatus() {
        return kycStatus;
    }
}
