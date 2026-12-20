package com.finflow.credit.billing.dto;

import com.finflow.credit.billing.domain.BillingStatement;
import com.finflow.credit.billing.domain.StatementLine;
import com.finflow.credit.billing.domain.StatementStatus;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.domain.Direction;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record StatementResponse(
        Long id,
        Long cardAccountId,
        LocalDate statementDate,
        LocalDate periodStart,
        LocalDate periodEnd,
        String currency,
        BigDecimal openingBalance,
        BigDecimal paymentsCredits,
        BigDecimal purchasesDebits,
        BigDecimal fees,
        BigDecimal interest,
        BigDecimal closingBalance,
        BigDecimal totalDue,
        BigDecimal minimumDue,
        LocalDate dueDate,
        BigDecimal paidAmount,
        StatementStatus status,
        List<Line> lines
) {
    public record Line(Long transactionId, Instant postedAt, CardTransactionType type, Direction direction,
                       String description, BigDecimal amount) {
        public static Line from(StatementLine l) {
            return new Line(l.getTransactionId(), l.getPostedAt(), l.getType(), l.getDirection(), l.getDescription(),
                    l.getAmount());
        }
    }

    public static StatementResponse from(BillingStatement s, List<StatementLine> lines) {
        return new StatementResponse(s.getId(), s.getCardAccountId(), s.getStatementDate(), s.getPeriodStart(),
                s.getPeriodEnd(), s.getCurrency(), s.getOpeningBalance(), s.getPaymentsCredits(),
                s.getPurchasesDebits(), s.getFees(), s.getInterest(), s.getClosingBalance(), s.getTotalDue(),
                s.getMinimumDue(), s.getDueDate(), s.getPaidAmount(), s.getStatus(),
                lines == null ? null : lines.stream().map(Line::from).toList());
    }

    public static StatementResponse summary(BillingStatement s) {
        return from(s, null);
    }
}
