package com.finflow.wallet.saga.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.finflow.wallet.common.Masking;
import com.finflow.wallet.saga.BankTransferSaga;
import com.finflow.wallet.saga.SagaStatus;
import com.finflow.wallet.saga.SagaType;

import java.math.BigDecimal;
import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SagaResponse(
        String sagaId,
        SagaType type,
        Long walletId,
        String accountIdMasked,
        BigDecimal amount,
        String currency,
        SagaStatus status,
        String failureReason,
        int publishAttempts,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt
) {

    public static SagaResponse from(BankTransferSaga s) {
        return new SagaResponse(
                s.getId(),
                s.getSagaType(),
                s.getWalletId(),
                Masking.account(s.getBankAccountId()),
                s.getAmount(),
                s.getCurrency(),
                s.getStatus(),
                s.getFailureReason(),
                s.getPublishAttempts(),
                s.getCreatedAt(),
                s.getUpdatedAt(),
                s.getCompletedAt()
        );
    }
}
