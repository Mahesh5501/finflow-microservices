package com.finflow.wallet.saga;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** State machine guards of {@link BankTransferSaga}. */
class BankTransferSagaTest {

    private static BankTransferSaga load() {
        return BankTransferSaga.load(1L, 10L, "ACC-1234", new BigDecimal("100.00"), "INR");
    }

    private static BankTransferSaga unload() {
        return BankTransferSaga.unload(1L, 10L, "ACC-1234", new BigDecimal("100.00"), "INR", 55L);
    }

    @Test
    void newSagaIsPending() {
        BankTransferSaga saga = load();
        assertEquals(SagaStatus.PENDING, saga.getStatus());
        assertEquals(1, saga.getPublishAttempts());
        assertNotNull(saga.getId());
    }

    @Test
    void loadCompletes() {
        BankTransferSaga saga = load();
        saga.complete(9L);
        assertEquals(SagaStatus.COMPLETED, saga.getStatus());
        assertEquals(9L, saga.getFinalJournalId());
        assertNotNull(saga.getCompletedAt());
    }

    @Test
    void loadFailsWithoutCompensation() {
        BankTransferSaga saga = load();
        saga.fail("INSUFFICIENT_FUNDS");
        assertEquals(SagaStatus.FAILED, saga.getStatus());
        assertEquals("INSUFFICIENT_FUNDS", saga.getFailureReason());
        assertThrows(IllegalStateException.class, () -> load().compensate("x", 1L));
    }

    @Test
    void unloadFailureIsCompensatedNotFailed() {
        BankTransferSaga saga = unload();
        assertThrows(IllegalStateException.class, () -> saga.fail("x"));
        saga.compensate("ACCOUNT_FROZEN", 77L);
        assertEquals(SagaStatus.COMPENSATED, saga.getStatus());
        assertEquals(77L, saga.getFinalJournalId());
        assertEquals(55L, saga.getHoldJournalId());
    }

    @Test
    void terminalSagaRejectsFurtherTransitions() {
        BankTransferSaga saga = unload();
        saga.complete(3L);
        assertThrows(IllegalStateException.class, () -> saga.complete(4L));
        assertThrows(IllegalStateException.class, () -> saga.compensate("late", 5L));
        assertThrows(IllegalStateException.class, () -> saga.markRepublished(java.time.Instant.now()));
    }

    @Test
    void republishIncrementsAttempts() {
        BankTransferSaga saga = load();
        saga.markRepublished(java.time.Instant.now());
        assertEquals(2, saga.getPublishAttempts());
    }
}
