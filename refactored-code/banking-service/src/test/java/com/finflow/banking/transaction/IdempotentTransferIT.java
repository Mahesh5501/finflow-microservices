package com.finflow.banking.transaction;

import com.finflow.banking.account.api.dto.AccountDtos.AccountResponse;
import com.finflow.banking.account.api.dto.AccountDtos.OpenAccountRequest;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.idempotency.IdempotentResult;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.support.AbstractIntegrationTest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.TransactionResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.TransferRequest;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class IdempotentTransferIT extends AbstractIntegrationTest {

    @Test
    void sequentialDuplicateTransferIsReplayedNotRePosted() {
        AuthenticatedUser owner = customer(newCustomerId());
        AccountResponse from = openFunded(owner, AccountType.SAVINGS, "10000.00");
        AccountResponse to = accountService.open(customer(newCustomerId()),
                new OpenAccountRequest(AccountType.SAVINGS, "INR", null));
        String key = UUID.randomUUID().toString();
        TransferRequest request = new TransferRequest(from.accountNumber(), to.accountNumber(),
                new BigDecimal("750.25"), "INR", "rent");

        IdempotentResult<TransactionResponse> first = transactionService.transfer(owner, key, request);
        IdempotentResult<TransactionResponse> second = transactionService.transfer(owner, key, request);

        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.status()).isEqualTo(first.status());
        assertThat(second.body().transactionId()).isEqualTo(first.body().transactionId());
        assertThat(transferJournals(key)).isEqualTo(1);
        assertThat(ledgerBalance(from.id())).isEqualByComparingTo("9249.75");
        assertThat(ledgerBalance(to.id())).isEqualByComparingTo("750.25");

        TransferRequest changed = new TransferRequest(from.accountNumber(), to.accountNumber(),
                new BigDecimal("999.00"), "INR", "rent");
        assertThatThrownBy(() -> transactionService.transfer(owner, key, changed))
                .isInstanceOfSatisfying(BankingException.class,
                        ex -> assertThat(ex.code()).isEqualTo("IDEMPOTENCY_KEY_REUSED"));
        assertThat(transferJournals(key)).isEqualTo(1);
    }

    @Test
    void concurrentDuplicateTransfersPostExactlyOnce() throws Exception {
        AuthenticatedUser owner = customer(newCustomerId());
        AccountResponse from = openFunded(owner, AccountType.SAVINGS, "10000.00");
        AccountResponse to = accountService.open(customer(newCustomerId()),
                new OpenAccountRequest(AccountType.SAVINGS, "INR", null));
        String key = UUID.randomUUID().toString();
        TransferRequest request = new TransferRequest(from.accountNumber(), to.accountNumber(),
                new BigDecimal("100.00"), "INR", "split bill");

        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<String> transactionIds = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<String> conflicts = new ConcurrentLinkedQueue<>();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        transactionIds.add(transactionService.transfer(owner, key, request).body().transactionId());
                    } catch (BankingException ex) {
                        conflicts.add(ex.code());
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(transactionIds).isNotEmpty();
        assertThat(transactionIds.stream().distinct()).hasSize(1);
        assertThat(conflicts).allMatch("IDEMPOTENCY_IN_PROGRESS"::equals);
        assertThat(transferJournals(key)).isEqualTo(1);
        assertThat(ledgerBalance(from.id())).isEqualByComparingTo("9900.00");
        assertThat(ledgerBalance(to.id())).isEqualByComparingTo("100.00");
    }

    private int transferJournals(String key) {
        return jdbc.queryForObject(
                "select count(*) from journal_entries where type = 'INTERNAL_TRANSFER' and idempotency_key = ?",
                Integer.class, key);
    }
}
