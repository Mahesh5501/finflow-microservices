package com.finflow.banking.ledger.domain;

/** Origin of a journal. {@code SELF_SERVICE_SIMULATED}/{@code EXTERNAL_RAIL_SIMULATED} mark simulated money movement. */
public enum Channel {
    BRANCH_CASH,
    SELF_SERVICE_SIMULATED,
    ONLINE,
    BACK_OFFICE,
    EXTERNAL_RAIL_SIMULATED,
    SAGA,
    SYSTEM
}
