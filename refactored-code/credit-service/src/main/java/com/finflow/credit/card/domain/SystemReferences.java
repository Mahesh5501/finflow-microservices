package com.finflow.credit.card.domain;

import java.time.LocalDate;

/**
 * Deterministic merchant references for system postings. The {@code ~} prefix is rejected by the merchant reference
 * validation, so customer/merchant postings can never collide with them.
 */
public final class SystemReferences {

    private SystemReferences() {
    }

    public static String payment(Long paymentId) {
        return "~PAYMENT-" + paymentId;
    }

    public static String interest(Long accountId, LocalDate statementDate) {
        return "~INTEREST-" + accountId + "-" + statementDate;
    }

    public static String lateFee(Long statementId) {
        return "~LATEFEE-" + statementId;
    }

    public static String disputeCredit(Long disputeId) {
        return "~DISPUTE-CREDIT-" + disputeId;
    }

    public static String disputeReversal(Long disputeId) {
        return "~DISPUTE-REVERSAL-" + disputeId;
    }
}
