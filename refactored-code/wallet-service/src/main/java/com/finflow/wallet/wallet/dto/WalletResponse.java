package com.finflow.wallet.wallet.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.finflow.wallet.wallet.domain.Wallet;
import com.finflow.wallet.wallet.domain.WalletStatus;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Stable API view of a wallet. The first six fields are the original contract (commerce reads
 * {@code walletId,userId,currency}); later fields are additive.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WalletResponse(
        Long walletId,
        Long userId,
        BigDecimal balance,
        String currency,
        WalletStatus status,
        Instant createdAt,
        String frozenReason,
        Instant updatedAt
) {

    public static WalletResponse from(Wallet wallet) {
        return new WalletResponse(
                wallet.getId(),
                wallet.getUserId(),
                wallet.getBalance(),
                wallet.getCurrency(),
                wallet.getStatus(),
                wallet.getCreatedAt(),
                wallet.getFrozenReason(),
                wallet.getUpdatedAt()
        );
    }
}
