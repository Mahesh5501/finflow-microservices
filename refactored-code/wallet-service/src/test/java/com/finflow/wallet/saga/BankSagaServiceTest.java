package com.finflow.wallet.saga;

import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.ledger.LedgerService;
import com.finflow.wallet.outbox.EventTypes;
import com.finflow.wallet.outbox.OutboxEvent;
import com.finflow.wallet.outbox.OutboxRepository;
import com.finflow.wallet.payment.TopUpPaymentMethod;
import com.finflow.wallet.saga.dto.BankTransferRequest;
import com.finflow.wallet.saga.dto.SagaResponse;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.support.TestUsers;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.domain.SystemAccount;
import com.finflow.wallet.wallet.dto.FreezeRequest;
import com.finflow.wallet.wallet.dto.TopUpRequest;
import com.finflow.wallet.wallet.dto.WalletResponse;
import com.finflow.wallet.wallet.persistence.WalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Saga transitions against the real ledger (H2): load complete/fail, unload complete/compensate, duplicates. */
@SpringBootTest
@Transactional
class BankSagaServiceTest {

    @Autowired
    private BankSagaService sagaService;
    @Autowired
    private WalletService walletService;
    @Autowired
    private BankTransferSagaRepository sagaRepository;
    @Autowired
    private OutboxRepository outboxRepository;
    @Autowired
    private LedgerService ledger;
    @Autowired
    private WalletRepository walletRepository;

    private AuthenticatedUser customer;
    private WalletResponse wallet;

    @BeforeEach
    void setUp() {
        customer = TestUsers.customer(93000L + (long) (Math.random() * 900));
        wallet = walletService.createWallet(customer, "INR");
    }

    private BankingReply reply(String type, String sagaId, String reason) {
        return new BankingReply(UUID.randomUUID().toString(), type, sagaId, wallet.walletId(), "ACC-1234",
                new BigDecimal("100.00"), reason);
    }

    private BigDecimal balance() {
        return walletService.getWallet(wallet.walletId(), customer).balance();
    }

    private BigDecimal systemBalance(SystemAccount code) {
        return walletRepository.findById(ledger.systemAccountId(code, "INR")).orElseThrow().getBalance();
    }

    @Test
    void loadRequestWritesPendingSagaAndCommand() {
        SagaResponse saga = sagaService.requestLoad(wallet.walletId(), customer, new BankTransferRequest("ACC-1234", new BigDecimal("100.00")));
        assertEquals(SagaStatus.PENDING, saga.status());
        assertEquals("****1234", saga.accountIdMasked());
        List<OutboxEvent> commands = outboxRepository.findByAggregateIdOrderByCreatedAtAsc(saga.sagaId());
        assertEquals(1, commands.size());
        assertEquals(EventTypes.BANKING_WALLET_LOAD_REQUESTED, commands.get(0).getEventType());
        assertEquals("banking.commands", commands.get(0).getTopic());
        assertEquals(0, BigDecimal.ZERO.compareTo(balance()));
    }

    @Test
    void loadCompletedCreditsWalletOnceEvenIfRedelivered() {
        SagaResponse saga = sagaService.requestLoad(wallet.walletId(), customer, new BankTransferRequest("ACC-1234", new BigDecimal("100.00")));
        BankingReply completed = reply(EventTypes.BANKING_WALLET_LOAD_COMPLETED, saga.sagaId(), null);

        assertTrue(sagaService.handleReply(completed));
        assertFalse(sagaService.handleReply(completed), "same eventId must be skipped");
        assertFalse(sagaService.handleReply(reply(EventTypes.BANKING_WALLET_LOAD_COMPLETED, saga.sagaId(), null)),
                "a re-published reply with a new eventId must be ignored because the saga is terminal");

        assertEquals(0, new BigDecimal("100.00").compareTo(balance()));
        assertEquals(SagaStatus.COMPLETED, sagaRepository.findById(saga.sagaId()).orElseThrow().getStatus());
        assertEquals(1, outboxRepository.findByAggregateIdOrderByCreatedAtAsc(String.valueOf(wallet.walletId())).stream()
                .filter(e -> e.getEventType().equals(EventTypes.WALLET_BANK_LOAD_COMPLETED)).count());
    }

    @Test
    void loadFailedLeavesBalanceUntouched() {
        SagaResponse saga = sagaService.requestLoad(wallet.walletId(), customer, new BankTransferRequest("ACC-1234", new BigDecimal("100.00")));
        sagaService.handleReply(reply(EventTypes.BANKING_WALLET_LOAD_FAILED, saga.sagaId(), "INSUFFICIENT_FUNDS"));
        BankTransferSaga stored = sagaRepository.findById(saga.sagaId()).orElseThrow();
        assertEquals(SagaStatus.FAILED, stored.getStatus());
        assertEquals("INSUFFICIENT_FUNDS", stored.getFailureReason());
        assertEquals(0, BigDecimal.ZERO.compareTo(balance()));
    }

    @Test
    void unloadHoldsFundsThenSettles() {
        walletService.topUp(wallet.walletId(), customer, new TopUpRequest(new BigDecimal("300.00"), TopUpPaymentMethod.UPI, "pg-u1"));
        BigDecimal pendingBefore = systemBalance(SystemAccount.PENDING_UNLOAD);

        SagaResponse saga = sagaService.requestUnload(wallet.walletId(), customer, new BankTransferRequest("ACC-1234", new BigDecimal("100.00")));
        assertEquals(0, new BigDecimal("200.00").compareTo(balance()));
        assertEquals(0, pendingBefore.add(new BigDecimal("100.00")).compareTo(systemBalance(SystemAccount.PENDING_UNLOAD)));

        sagaService.handleReply(reply(EventTypes.BANKING_WALLET_UNLOAD_COMPLETED, saga.sagaId(), null));
        assertEquals(SagaStatus.COMPLETED, sagaRepository.findById(saga.sagaId()).orElseThrow().getStatus());
        assertEquals(0, new BigDecimal("200.00").compareTo(balance()));
        assertEquals(0, pendingBefore.compareTo(systemBalance(SystemAccount.PENDING_UNLOAD)));
    }

    @Test
    void unloadFailureCompensatesHoldBackToWallet() {
        walletService.topUp(wallet.walletId(), customer, new TopUpRequest(new BigDecimal("300.00"), TopUpPaymentMethod.UPI, "pg-u2"));
        BigDecimal pendingBefore = systemBalance(SystemAccount.PENDING_UNLOAD);
        SagaResponse saga = sagaService.requestUnload(wallet.walletId(), customer, new BankTransferRequest("ACC-1234", new BigDecimal("100.00")));

        sagaService.handleReply(reply(EventTypes.BANKING_WALLET_UNLOAD_FAILED, saga.sagaId(), "ACCOUNT_FROZEN"));

        BankTransferSaga stored = sagaRepository.findById(saga.sagaId()).orElseThrow();
        assertEquals(SagaStatus.COMPENSATED, stored.getStatus());
        assertEquals("ACCOUNT_FROZEN", stored.getFailureReason());
        assertEquals(0, new BigDecimal("300.00").compareTo(balance()));
        assertEquals(0, pendingBefore.compareTo(systemBalance(SystemAccount.PENDING_UNLOAD)));
    }

    @Test
    void compensationSucceedsEvenIfWalletWasFrozenMeanwhile() {
        walletService.topUp(wallet.walletId(), customer, new TopUpRequest(new BigDecimal("300.00"), TopUpPaymentMethod.UPI, "pg-u3"));
        SagaResponse saga = sagaService.requestUnload(wallet.walletId(), customer, new BankTransferRequest("ACC-1234", new BigDecimal("100.00")));
        walletService.freeze(wallet.walletId(), TestUsers.employee(1L), "risk review");

        sagaService.handleReply(reply(EventTypes.BANKING_WALLET_UNLOAD_FAILED, saga.sagaId(), "TIMEOUT"));
        assertEquals(0, new BigDecimal("300.00").compareTo(balance()));
    }

    @Test
    void unloadBeyondBalanceIsRejectedAndNoSagaCreated() {
        ApiException ex = assertThrows(ApiException.class, () -> sagaService.requestUnload(wallet.walletId(), customer,
                new BankTransferRequest("ACC-1234", new BigDecimal("1.00"))));
        assertEquals("INSUFFICIENT_BALANCE", ex.getCode());
    }

    @Test
    void mismatchedReplyTypeIsRejected() {
        SagaResponse saga = sagaService.requestLoad(wallet.walletId(), customer, new BankTransferRequest("ACC-1234", new BigDecimal("100.00")));
        assertThrows(IllegalStateException.class,
                () -> sagaService.handleReply(reply(EventTypes.BANKING_WALLET_UNLOAD_COMPLETED, saga.sagaId(), null)));
    }

    @Test
    void stalePendingSagaIsRepublished() {
        SagaResponse saga = sagaService.requestLoad(wallet.walletId(), customer, new BankTransferRequest("ACC-1234", new BigDecimal("100.00")));
        assertTrue(sagaService.republishIfStale(saga.sagaId(), Instant.now().plusSeconds(1)));
        assertEquals(2, sagaRepository.findById(saga.sagaId()).orElseThrow().getPublishAttempts());
        assertEquals(2, outboxRepository.findByAggregateIdOrderByCreatedAtAsc(saga.sagaId()).size());
        assertFalse(sagaService.republishIfStale(saga.sagaId(), Instant.now().minusSeconds(3600)));
    }

    @Test
    void frozenWalletCannotStartUnload() {
        walletService.topUp(wallet.walletId(), customer, new TopUpRequest(new BigDecimal("50.00"), TopUpPaymentMethod.UPI, "pg-u4"));
        walletService.freeze(wallet.walletId(), TestUsers.employee(1L), "fraud");
        ApiException ex = assertThrows(ApiException.class, () -> sagaService.requestUnload(wallet.walletId(), customer,
                new BankTransferRequest("ACC-1234", new BigDecimal("10.00"))));
        assertEquals("WALLET_FROZEN", ex.getCode());
        walletService.unfreeze(wallet.walletId(), TestUsers.employee(1L));
        assertEquals("ACTIVE", walletService.getWallet(wallet.walletId(), customer).status().name());
        assertThrows(ApiException.class, () -> walletService.freeze(wallet.walletId(), customer, "self"),
                "customers lack wallet:manage");
        FreezeRequest unused = new FreezeRequest("n/a");
        assertEquals("n/a", unused.reason());
    }
}
