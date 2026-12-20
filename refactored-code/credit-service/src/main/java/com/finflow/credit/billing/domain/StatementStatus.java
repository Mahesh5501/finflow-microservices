package com.finflow.credit.billing.domain;

/** OPEN: less than minimum paid; PAID_MIN: minimum (not total) paid; PAID_FULL; OVERDUE: minimum unpaid after due date. */
public enum StatementStatus {
    OPEN,
    PAID_MIN,
    PAID_FULL,
    OVERDUE
}
