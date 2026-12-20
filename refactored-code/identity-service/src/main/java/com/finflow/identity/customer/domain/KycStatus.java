package com.finflow.identity.customer.domain;

/** Customer-level KYC summary, derived from the latest submission. */
public enum KycStatus {
    NOT_SUBMITTED,
    PENDING_REVIEW,
    APPROVED,
    REJECTED
}
