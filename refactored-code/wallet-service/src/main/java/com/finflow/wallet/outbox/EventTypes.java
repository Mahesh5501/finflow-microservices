package com.finflow.wallet.outbox;

/** Event type names from the platform blueprint (section 5). */
public final class EventTypes {

    public static final String SOURCE = "wallet-service";

    // wallet.events (produced)
    public static final String WALLET_CREATED = "wallet.created";
    public static final String WALLET_TOPPED_UP = "wallet.topped-up";
    public static final String WALLET_TRANSFER_COMPLETED = "wallet.transfer.completed";
    public static final String WALLET_PAYMENT_CAPTURED = "wallet.payment.captured";
    public static final String WALLET_REFUND_COMPLETED = "wallet.refund.completed";
    public static final String WALLET_FROZEN = "wallet.frozen";
    public static final String WALLET_UNFROZEN = "wallet.unfrozen";
    public static final String WALLET_BANK_LOAD_COMPLETED = "wallet.bank-load.completed";
    public static final String WALLET_BANK_LOAD_FAILED = "wallet.bank-load.failed";
    public static final String WALLET_BANK_UNLOAD_COMPLETED = "wallet.bank-unload.completed";
    public static final String WALLET_BANK_UNLOAD_FAILED = "wallet.bank-unload.failed";

    // banking.commands (produced)
    public static final String BANKING_WALLET_LOAD_REQUESTED = "banking.wallet-load.requested";
    public static final String BANKING_WALLET_UNLOAD_REQUESTED = "banking.wallet-unload.requested";

    // banking.events (consumed)
    public static final String BANKING_WALLET_LOAD_COMPLETED = "banking.wallet-load.completed";
    public static final String BANKING_WALLET_LOAD_FAILED = "banking.wallet-load.failed";
    public static final String BANKING_WALLET_UNLOAD_COMPLETED = "banking.wallet-unload.completed";
    public static final String BANKING_WALLET_UNLOAD_FAILED = "banking.wallet-unload.failed";

    // identity.events (consumed)
    public static final String IDENTITY_CUSTOMER_STATUS_CHANGED = "identity.customer.status-changed";

    private EventTypes() {
    }
}
