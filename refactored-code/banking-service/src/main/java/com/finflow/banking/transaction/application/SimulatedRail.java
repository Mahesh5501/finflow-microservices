package com.finflow.banking.transaction.application;

import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.transaction.domain.ExternalTransfer;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * SIMULATED interbank rail (no real NEFT/IMPS/RTGS connectivity). Deterministic outcomes for demos and tests:
 * IFSC bank code equal to {@code finflow.banking.external.failing-bank-code} (default FAIL) is rejected,
 * beneficiary accounts ending in 0000 are invalid; everything else settles.
 */
@Component
public class SimulatedRail {

    public record Outcome(boolean settled, String failureReason, String railReference) {
    }

    private final BankingProperties properties;

    public SimulatedRail(BankingProperties properties) {
        this.properties = properties;
    }

    public Outcome submit(ExternalTransfer transfer) {
        String railReference = References.next("SIMRAIL").substring(0, 28);
        String bankCode = transfer.getBeneficiaryIfsc().substring(0, 4).toUpperCase(Locale.ROOT);
        if (bankCode.equals(properties.external().failingBankCode().toUpperCase(Locale.ROOT))) {
            return new Outcome(false, "BENEFICIARY_BANK_REJECTED", railReference);
        }
        if (transfer.getBeneficiaryAccountNumber().endsWith("0000")) {
            return new Outcome(false, "INVALID_BENEFICIARY_ACCOUNT", railReference);
        }
        return new Outcome(true, null, railReference);
    }
}
