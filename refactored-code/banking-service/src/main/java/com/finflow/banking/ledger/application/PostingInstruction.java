package com.finflow.banking.ledger.application;

import com.finflow.banking.ledger.domain.Direction;

import java.math.BigDecimal;

public record PostingInstruction(
        Long accountId,
        Direction direction,
        BigDecimal amount,
        FundsCheck fundsCheck,
        LimitCategory limitCategory
) {

    public static PostingInstruction debit(Long accountId, BigDecimal amount, FundsCheck fundsCheck,
                                           LimitCategory limitCategory) {
        return new PostingInstruction(accountId, Direction.DEBIT, amount, fundsCheck, limitCategory);
    }

    public static PostingInstruction debit(Long accountId, BigDecimal amount) {
        return debit(accountId, amount, FundsCheck.NONE, LimitCategory.NONE);
    }

    public static PostingInstruction credit(Long accountId, BigDecimal amount) {
        return new PostingInstruction(accountId, Direction.CREDIT, amount, FundsCheck.NONE, LimitCategory.NONE);
    }
}
