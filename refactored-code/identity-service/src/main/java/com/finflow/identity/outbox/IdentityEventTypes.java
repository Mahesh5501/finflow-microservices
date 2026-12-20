package com.finflow.identity.outbox;

/** Event types published on {@code identity.events} (blueprint section 5). */
public final class IdentityEventTypes {

    public static final String CUSTOMER_REGISTERED = "identity.customer.registered";
    public static final String KYC_SUBMITTED = "identity.kyc.submitted";
    public static final String KYC_APPROVED = "identity.kyc.approved";
    public static final String KYC_REJECTED = "identity.kyc.rejected";
    public static final String CUSTOMER_STATUS_CHANGED = "identity.customer.status-changed";

    public static final String AGGREGATE_CUSTOMER = "CUSTOMER";

    private IdentityEventTypes() {
    }
}
