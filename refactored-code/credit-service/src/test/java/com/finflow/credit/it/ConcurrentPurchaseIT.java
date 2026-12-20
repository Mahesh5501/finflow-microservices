package com.finflow.credit.it;

import com.finflow.credit.card.application.CardTransactionService;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.dto.CardResponse;
import com.finflow.credit.card.dto.PurchaseRequest;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 20 parallel ₹1,000 purchases against a ₹10,000 limit: exactly 10 succeed and the limit is never exceeded. */
class ConcurrentPurchaseIT extends AbstractIntegrationTest {

    @Autowired
    private CardTransactionService transactions;
    @Autowired
    private CardAccountRepository accounts;

    @Test
    void concurrentPurchasesNeverExceedTheCreditLimit() throws Exception {
        AuthenticatedUser customer = newCustomer();
        CardResponse card = activeCard(customer, new BigDecimal("10000"));
        assertThat(accounts.findById(card.cardAccountId()).orElseThrow().getCreditLimit())
                .isEqualByComparingTo("10000");

        int attempts = 20;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger approved = new AtomicInteger();
        AtomicInteger declined = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) {
                String reference = "ORDER-CONC-" + i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        transactions.purchase(card.id(), new PurchaseRequest(new BigDecimal("1000.00"), "INR",
                                "Grocer", "5411", reference, null), customer);
                        approved.incrementAndGet();
                    } catch (ApiException ex) {
                        assertThat(ex.getCode()).isEqualTo("INSUFFICIENT_CREDIT");
                        declined.incrementAndGet();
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

        CardAccount account = accounts.findById(card.cardAccountId()).orElseThrow();
        assertThat(approved.get()).isEqualTo(10);
        assertThat(declined.get()).isEqualTo(10);
        assertThat(account.getOutstanding()).isEqualByComparingTo("10000.00");
        assertThat(account.getAvailableCredit()).isEqualByComparingTo("0");
    }
}
