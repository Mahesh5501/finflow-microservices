package com.finflow.banking.transaction;

import com.finflow.banking.account.api.dto.AccountDtos.AccountResponse;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.support.AbstractIntegrationTest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.WithdrawalRequest;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class ConcurrentWithdrawalIT extends AbstractIntegrationTest {

    private static final int THREADS = 20;

    @Test
    void concurrentWithdrawalsNeverOverdrawTheAccount() throws Exception {
        AuthenticatedUser owner = customer(newCustomerId());
        AccountResponse account = openFunded(owner, AccountType.CURRENT, "1000.00");

        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        ConcurrentLinkedQueue<String> rejections = new ConcurrentLinkedQueue<>();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        transactionService.withdraw(owner, UUID.randomUUID().toString(),
                                new WithdrawalRequest(account.accountNumber(), new BigDecimal("100.00"), "INR", "atm"));
                        succeeded.incrementAndGet();
                    } catch (BankingException ex) {
                        rejections.add(ex.code());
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

        assertThat(succeeded.get()).isEqualTo(10);
        assertThat(rejections).hasSize(10).containsOnly("INSUFFICIENT_FUNDS");
        assertThat(ledgerBalance(account.id())).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("""
                select count(*) from ledger_postings p join journal_entries j on j.id = p.journal_id
                where p.account_id = ? and j.type = 'WITHDRAWAL' and j.status = 'POSTED'
                """, Integer.class, account.id())).isEqualTo(10);
        assertThat(jdbc.queryForObject(
                "select min(balance_after) from ledger_postings where account_id = ?", BigDecimal.class, account.id()))
                .isGreaterThanOrEqualTo(BigDecimal.ZERO);
    }
}
