package com.finflow.credit.card.domain;

public enum CardTransactionType {
    PURCHASE(Direction.DEBIT),
    REFUND(Direction.CREDIT),
    PAYMENT(Direction.CREDIT),
    INTEREST(Direction.DEBIT),
    LATE_FEE(Direction.DEBIT),
    DISPUTE_CREDIT(Direction.CREDIT),
    DISPUTE_REVERSAL(Direction.DEBIT);

    private final Direction direction;

    CardTransactionType(Direction direction) {
        this.direction = direction;
    }

    public Direction direction() {
        return direction;
    }
}
