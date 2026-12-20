package com.finflow.banking.messaging;

public final class EventTypes {

    public static final String SOURCE = "banking-service";

    public static final String ACCOUNT_OPENED = "banking.account.opened";
    public static final String ACCOUNT_STATUS_CHANGED = "banking.account.status-changed";
    public static final String TRANSACTION_POSTED = "banking.transaction.posted";
    public static final String TRANSACTION_REVERSED = "banking.transaction.reversed";
    public static final String LOW_BALANCE = "banking.low-balance";

    public static final String WALLET_LOAD_REQUESTED = "banking.wallet-load.requested";
    public static final String WALLET_LOAD_COMPLETED = "banking.wallet-load.completed";
    public static final String WALLET_LOAD_FAILED = "banking.wallet-load.failed";
    public static final String WALLET_UNLOAD_REQUESTED = "banking.wallet-unload.requested";
    public static final String WALLET_UNLOAD_COMPLETED = "banking.wallet-unload.completed";
    public static final String WALLET_UNLOAD_FAILED = "banking.wallet-unload.failed";
    public static final String CREDIT_DISBURSEMENT_REQUESTED = "banking.credit-disbursement.requested";
    public static final String CREDIT_DISBURSEMENT_COMPLETED = "banking.credit-disbursement.completed";
    public static final String CREDIT_DISBURSEMENT_FAILED = "banking.credit-disbursement.failed";
    public static final String CREDIT_DEBIT_REQUESTED = "banking.credit-debit.requested";
    public static final String CREDIT_DEBIT_COMPLETED = "banking.credit-debit.completed";
    public static final String CREDIT_DEBIT_FAILED = "banking.credit-debit.failed";

    public static final String IDENTITY_CUSTOMER_STATUS_CHANGED = "identity.customer.status-changed";

    private EventTypes() {
    }
}
