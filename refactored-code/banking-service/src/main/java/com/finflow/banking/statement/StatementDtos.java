package com.finflow.banking.statement;

import com.finflow.banking.ledger.domain.JournalType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class StatementDtos {

    private StatementDtos() {
    }

    public record StatementLine(
            Instant postedAt,
            String transactionId,
            JournalType type,
            String reference,
            String narrative,
            BigDecimal debit,
            BigDecimal credit,
            BigDecimal balanceAfter
    ) {
    }

    public record StatementResponse(
            Long accountId,
            String accountNumberMasked,
            String currency,
            LocalDate from,
            LocalDate to,
            String timeZone,
            BigDecimal openingBalance,
            BigDecimal totalDebits,
            BigDecimal totalCredits,
            BigDecimal closingBalance,
            int lineCount,
            List<StatementLine> lines,
            Instant generatedAt
    ) {
    }
}
