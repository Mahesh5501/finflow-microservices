package com.finflow.wallet.wallet.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.finflow.wallet.ledger.JournalType;
import com.finflow.wallet.wallet.domain.Direction;
import com.finflow.wallet.wallet.domain.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;

/** One wallet posting with its journal context (cursor-paginated history). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HistoryItem(
        Long postingId,
        Long journalId,
        JournalType journalType,
        TransactionType type,
        Direction direction,
        BigDecimal amount,
        BigDecimal balanceAfter,
        String currency,
        String reference,
        String description,
        Instant createdAt
) {
}
