package com.finflow.commerce.payment;

import java.util.Optional;

/**
 * Reads a wallet capture without a customer JWT. Used by the payment recovery job.
 * The simulated provider has nothing to look up.
 */
public interface WalletCaptureProbe {

    Optional<CapturedPayment> find(long orderId);

    boolean refundRemaining(long orderId, String idempotencyKey);

    record CapturedPayment(long walletId, long journalId, String status) {
    }

    final class Unavailable implements WalletCaptureProbe {
        @Override
        public Optional<CapturedPayment> find(long orderId) {
            return Optional.empty();
        }

        @Override
        public boolean refundRemaining(long orderId, String idempotencyKey) {
            return false;
        }
    }
}
