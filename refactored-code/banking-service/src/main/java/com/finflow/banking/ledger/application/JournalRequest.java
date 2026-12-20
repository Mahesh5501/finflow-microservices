package com.finflow.banking.ledger.application;

import com.finflow.banking.ledger.domain.Channel;
import com.finflow.banking.ledger.domain.JournalType;

import java.util.List;

/**
 * Input to {@link LedgerService#post}. {@code systemPosting} bypasses customer-status and account-status checks
 * (except CLOSED) and is reserved for reversals/auto-reversals initiated by the bank itself.
 */
public record JournalRequest(
        JournalType type,
        String reference,
        String narrative,
        Channel channel,
        String currency,
        String idempotencyKey,
        String createdBy,
        String reversalOf,
        boolean systemPosting,
        List<PostingInstruction> postings
) {

    public JournalRequest {
        postings = postings == null ? List.of() : List.copyOf(postings);
    }

    public static JournalRequest of(JournalType type, String reference, String narrative, Channel channel,
                                    String currency, String idempotencyKey, String createdBy,
                                    List<PostingInstruction> postings) {
        return new JournalRequest(type, reference, narrative, channel, currency, idempotencyKey, createdBy, null,
                false, postings);
    }
}
