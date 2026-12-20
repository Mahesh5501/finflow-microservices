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
import jakarta.persistence.Version;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * One KYC attempt. The document number is stored only as HMAC hash + last 4.
 * SUBMITTED → APPROVED | REJECTED (by a reviewer other than the customer).
 */
@Getter
@Entity
@Table(name = "kyc_submission")
public class KycSubmission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "submission_id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "document_type", nullable = false, length = 30)
    private KycDocumentType documentType;

    @Column(name = "document_number_hash", nullable = false, length = 64)
    private String documentNumberHash;

    @Column(name = "document_number_last4", nullable = false, length = 4)
    private String documentNumberLast4;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 20)
    private KycSubmissionStatus status;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "rejection_reason", length = 255)
    private String rejectionReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected KycSubmission() {
    }

    public KycSubmission(Long userId, KycDocumentType documentType, String documentNumberHash, String documentNumberLast4) {
        this.userId = userId;
        this.documentType = documentType;
        this.documentNumberHash = documentNumberHash;
        this.documentNumberLast4 = documentNumberLast4;
        this.status = KycSubmissionStatus.SUBMITTED;
        // Millisecond precision keeps cursor pagination exact.
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    public boolean isPending() {
        return status == KycSubmissionStatus.SUBMITTED;
    }

    public void approve(Long reviewerUserId) {
        requireReviewable(reviewerUserId);
        this.status = KycSubmissionStatus.APPROVED;
        this.reviewedBy = reviewerUserId;
        this.reviewedAt = Instant.now();
    }

    public void reject(Long reviewerUserId, String reason) {
        requireReviewable(reviewerUserId);
        this.status = KycSubmissionStatus.REJECTED;
        this.reviewedBy = reviewerUserId;
        this.reviewedAt = Instant.now();
        this.rejectionReason = reason;
    }

    private void requireReviewable(Long reviewerUserId) {
        if (!isPending()) {
            throw ApiException.conflict("KYC_ALREADY_REVIEWED", "KYC submission was already " + status);
        }
        if (userId.equals(reviewerUserId)) {
            throw ApiException.forbidden("KYC_SELF_REVIEW", "Reviewers cannot decide their own KYC submission");
        }
    }
}
