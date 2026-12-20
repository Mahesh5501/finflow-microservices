package com.finflow.wallet.ledger;

import com.finflow.wallet.common.Money;
import com.finflow.wallet.wallet.domain.Direction;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Unposted journal: a list of legs that must balance (Σdebit = Σcredit) before {@link LedgerService} writes it.
 */
public final class JournalDraft {

    public record Leg(Long accountId, Direction direction, BigDecimal amount) {
    }

    private final JournalType type;
    private final String currency;
    private final String reference;
    private final String description;
    private final String initiatedBy;
    private final List<Leg> legs = new ArrayList<>();

    private JournalDraft(JournalType type, String currency, String reference, String description, String initiatedBy) {
        this.type = type;
        this.currency = currency;
        this.reference = reference;
        this.description = description;
        this.initiatedBy = initiatedBy;
    }

    public static JournalDraft of(JournalType type, String currency, String reference, String description, String initiatedBy) {
        return new JournalDraft(type, currency, reference, description, initiatedBy);
    }

    /** Convenience for the common two-leg move: DR {@code debitAccountId} / CR {@code creditAccountId}. */
    public static JournalDraft transfer(
            JournalType type,
            String currency,
            Long debitAccountId,
            Long creditAccountId,
            BigDecimal amount,
            String reference,
            String description,
            String initiatedBy
    ) {
        return of(type, currency, reference, description, initiatedBy)
                .debit(debitAccountId, amount)
                .credit(creditAccountId, amount);
    }

    public JournalDraft debit(Long accountId, BigDecimal amount) {
        legs.add(new Leg(accountId, Direction.DEBIT, Money.of(amount)));
        return this;
    }

    public JournalDraft credit(Long accountId, BigDecimal amount) {
        legs.add(new Leg(accountId, Direction.CREDIT, Money.of(amount)));
        return this;
    }

    /** Enforces the double-entry invariant and basic leg sanity. */
    public void validate() {
        if (legs.size() < 2) {
            throw new IllegalStateException("A journal needs at least two postings");
        }
        BigDecimal debits = BigDecimal.ZERO;
        BigDecimal credits = BigDecimal.ZERO;
        for (Leg leg : legs) {
            if (leg.accountId() == null) {
                throw new IllegalStateException("Posting account is required");
            }
            if (!Money.isPositive(leg.amount())) {
                throw new IllegalStateException("Posting amount must be > 0");
            }
            if (leg.direction() == Direction.DEBIT) {
                debits = debits.add(leg.amount());
            } else {
                credits = credits.add(leg.amount());
            }
        }
        if (debits.compareTo(credits) != 0) {
            throw new IllegalStateException("Unbalanced journal: debits=" + debits + " credits=" + credits);
        }
    }

    public BigDecimal totalDebits() {
        return legs.stream()
                .filter(l -> l.direction() == Direction.DEBIT)
                .map(Leg::amount)
                .reduce(Money.zero(), BigDecimal::add);
    }

    public JournalType type() {
        return type;
    }

    public String currency() {
        return currency;
    }

    public String reference() {
        return reference;
    }

    public String description() {
        return description;
    }

    public String initiatedBy() {
        return initiatedBy;
    }

    public List<Leg> legs() {
        return List.copyOf(legs);
    }
}
