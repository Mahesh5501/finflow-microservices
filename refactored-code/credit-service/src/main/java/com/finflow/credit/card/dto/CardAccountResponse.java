package com.finflow.credit.card.dto;

import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardAccountStatus;
import com.finflow.credit.card.domain.ProductTier;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CardAccountResponse(
        Long id,
        Long customerUserId,
        ProductTier productTier,
        String currency,
        BigDecimal creditLimit,
        BigDecimal availableCredit,
        BigDecimal outstanding,
        BigDecimal billedBalance,
        BigDecimal unbilledBalance,
        BigDecimal apr,
        int cycleDay,
        CardAccountStatus status,
        LocalDate openedOn,
        LocalDate lastStatementDate,
        List<CardResponse> cards
) {
    public static CardAccountResponse from(CardAccount a, List<CardResponse> cards) {
        return new CardAccountResponse(a.getId(), a.getCustomerUserId(), a.getProductTier(), a.getCurrency(),
                a.getCreditLimit(), a.getAvailableCredit(), a.getOutstanding(), a.getBilledBalance(),
                a.getUnbilledBalance(), a.getApr(), a.getCycleDay(), a.getStatus(), a.getOpenedOn(),
                a.getLastStatementDate(), cards);
    }
}
