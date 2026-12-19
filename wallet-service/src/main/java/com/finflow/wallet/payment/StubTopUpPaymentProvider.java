package com.finflow.wallet.payment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * SIMULATED card/UPI/net-banking gateway — no real money moves and no card data is accepted.
 * Approves every capture except references starting with {@code decline} (deterministic failure path for tests/demos).
 * Replace with a real PG adapter implementing {@link TopUpPaymentProvider} ({@code wallet.topup.provider}).
 */
@Component
@ConditionalOnProperty(name = "wallet.topup.provider", havingValue = "stub")
public class StubTopUpPaymentProvider implements TopUpPaymentProvider {

    @Override
    public TopUpPaymentResult capture(
            Long userId,
            BigDecimal amount,
            String currency,
            TopUpPaymentMethod method,
            String clientPaymentReference
    ) {
        if (clientPaymentReference == null || clientPaymentReference.isBlank()) {
            return TopUpPaymentResult.declined("PAYMENT_REFERENCE_REQUIRED");
        }
        String reference = clientPaymentReference.trim();
        if (reference.toLowerCase(Locale.ROOT).startsWith("decline")) {
            return TopUpPaymentResult.declined("SIMULATED_DECLINE");
        }
        return TopUpPaymentResult.approved("sim-" + method.name().toLowerCase(Locale.ROOT) + "-" + reference);
    }
}
