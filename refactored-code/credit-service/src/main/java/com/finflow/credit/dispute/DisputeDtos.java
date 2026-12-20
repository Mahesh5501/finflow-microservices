package com.finflow.credit.dispute;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public final class DisputeDtos {

    private DisputeDtos() {
    }

    /** {@code amount} defaults to the full (unrefunded) purchase amount. */
    public record OpenDisputeRequest(
            @NotBlank @Size(max = 255) String reason,
            @DecimalMin("0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount
    ) {
    }

    public record ResolveDisputeRequest(@NotNull Dispute.Outcome outcome, @Size(max = 255) String note) {
    }

    public record DisputeResponse(
            Long id,
            Long cardAccountId,
            Long cardTransactionId,
            BigDecimal amount,
            String currency,
            String reason,
            Dispute.Status status,
            Long creditTransactionId,
            Long reversalTransactionId,
            String resolutionNote,
            Instant createdAt,
            Instant resolvedAt
    ) {
        public static DisputeResponse from(Dispute d) {
            return new DisputeResponse(d.getId(), d.getCardAccountId(), d.getCardTransactionId(), d.getAmount(),
                    d.getCurrency(), d.getReason(), d.getStatus(), d.getCreditTransactionId(),
                    d.getReversalTransactionId(), d.getResolutionNote(), d.getCreatedAt(), d.getResolvedAt());
        }
    }
}
