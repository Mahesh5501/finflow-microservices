package com.finflow.wallet.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Result of {@link LedgerService#post(JournalDraft)}: the journal, its postings and post-balances per account. */
public record PostedJournal(JournalEntry journal, List<Posting> postings, Map<Long, BigDecimal> balancesAfter) {

    public Long journalId() {
        return journal.getId();
    }

    public Instant createdAt() {
        return journal.getCreatedAt();
    }

    public BigDecimal balanceAfter(Long accountId) {
        return balancesAfter.get(accountId);
    }
}
