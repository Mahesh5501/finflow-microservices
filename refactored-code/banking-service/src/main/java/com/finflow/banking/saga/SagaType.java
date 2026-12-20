package com.finflow.banking.saga;

import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.messaging.EventTypes;

import java.util.Arrays;
import java.util.Optional;

public enum SagaType {
    WALLET_LOAD(EventTypes.WALLET_LOAD_REQUESTED, EventTypes.WALLET_LOAD_COMPLETED, EventTypes.WALLET_LOAD_FAILED,
            "sagaId", JournalType.WALLET_LOAD),
    WALLET_UNLOAD(EventTypes.WALLET_UNLOAD_REQUESTED, EventTypes.WALLET_UNLOAD_COMPLETED, EventTypes.WALLET_UNLOAD_FAILED,
            "sagaId", JournalType.WALLET_UNLOAD),
    CREDIT_DISBURSEMENT(EventTypes.CREDIT_DISBURSEMENT_REQUESTED, EventTypes.CREDIT_DISBURSEMENT_COMPLETED,
            EventTypes.CREDIT_DISBURSEMENT_FAILED, "requestId", JournalType.CREDIT_DISBURSEMENT),
    CREDIT_DEBIT(EventTypes.CREDIT_DEBIT_REQUESTED, EventTypes.CREDIT_DEBIT_COMPLETED, EventTypes.CREDIT_DEBIT_FAILED,
            "requestId", JournalType.CREDIT_DEBIT);

    private final String requestedType;
    private final String completedType;
    private final String failedType;
    private final String idField;
    private final JournalType journalType;

    SagaType(String requestedType, String completedType, String failedType, String idField, JournalType journalType) {
        this.requestedType = requestedType;
        this.completedType = completedType;
        this.failedType = failedType;
        this.idField = idField;
        this.journalType = journalType;
    }

    public static Optional<SagaType> fromRequestedType(String eventType) {
        return Arrays.stream(values()).filter(t -> t.requestedType.equals(eventType)).findFirst();
    }

    public String requestedType() {
        return requestedType;
    }

    public String completedType() {
        return completedType;
    }

    public String failedType() {
        return failedType;
    }

    public String idField() {
        return idField;
    }

    public JournalType journalType() {
        return journalType;
    }
}
