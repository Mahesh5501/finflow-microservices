package com.finflow.wallet.ledger;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Pure unit test of the double-entry invariant enforced before any posting is written. */
class JournalDraftTest {

    @Test
    void balancedTwoLegJournalIsValid() {
        JournalDraft draft = JournalDraft.transfer(JournalType.P2P_TRANSFER, "INR", 1L, 2L,
                new BigDecimal("10.00"), "ref", null, "user:1");
        assertDoesNotThrow(draft::validate);
        assertEquals(0, new BigDecimal("10.0000").compareTo(draft.totalDebits()));
    }

    @Test
    void balancedMultiLegJournalIsValid() {
        JournalDraft draft = JournalDraft.of(JournalType.PAYMENT_CAPTURE, "INR", "ref", null, "user:1")
                .debit(1L, new BigDecimal("100.00"))
                .credit(2L, new BigDecimal("98.00"))
                .credit(3L, new BigDecimal("2.00"));
        assertDoesNotThrow(draft::validate);
    }

    @Test
    void unbalancedJournalIsRejected() {
        JournalDraft draft = JournalDraft.of(JournalType.P2P_TRANSFER, "INR", "ref", null, "user:1")
                .debit(1L, new BigDecimal("10.00"))
                .credit(2L, new BigDecimal("9.99"));
        IllegalStateException ex = assertThrows(IllegalStateException.class, draft::validate);
        assertEquals(true, ex.getMessage().startsWith("Unbalanced journal"));
    }

    @Test
    void singleLegJournalIsRejected() {
        JournalDraft draft = JournalDraft.of(JournalType.TOP_UP, "INR", "ref", null, "user:1")
                .credit(2L, new BigDecimal("10.00"));
        assertThrows(IllegalStateException.class, draft::validate);
    }

    @Test
    void nonPositiveAmountIsRejected() {
        JournalDraft draft = JournalDraft.of(JournalType.TOP_UP, "INR", "ref", null, "user:1")
                .debit(1L, BigDecimal.ZERO)
                .credit(2L, BigDecimal.ZERO);
        assertThrows(IllegalStateException.class, draft::validate);
    }
}
