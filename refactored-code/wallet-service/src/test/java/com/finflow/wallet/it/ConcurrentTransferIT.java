package com.finflow.wallet.it;

import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.ledger.PostingRepository;
import com.finflow.wallet.payment.TopUpPaymentMethod;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.support.TestUsers;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.domain.Direction;
import com.finflow.wallet.wallet.dto.TopUpRequest;
import com.finflow.wallet.wallet.dto.TransferRequest;
import com.finflow.wallet.wallet.dto.WalletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Many threads transfer randomly between a ring of wallets on real MySQL. Ordered SELECT ... FOR UPDATE must
 * prevent deadlocks/lost updates: the total customer balance stays constant and the ledger stays balanced.
 */
@Testcontainers(disabledWithoutDocker = true)
class ConcurrentTransferIT extends AbstractContainersIT {

    private static final int WALLETS = 5;
    private static final int THREADS = 8;
    private static final int TRANSFERS_PER_THREAD = 40;
    private static final BigDecimal INITIAL = new BigDecimal("1000.00");

    @Autowired
    private WalletService walletService;
    @Autowired
    private PostingRepository postingRepository;

    @Test
    void concurrentP2PTransfersKeepTotalBalanceConstant() throws Exception {
        long base = 700_000L + ThreadLocalRandom.current().nextLong(100_000L) * 10;
        List<AuthenticatedUser> users = new ArrayList<>();
        List<Long> walletIds = new ArrayList<>();
        for (int i = 0; i < WALLETS; i++) {
            AuthenticatedUser user = TestUsers.customer(base + i);
            WalletResponse wallet = walletService.createWallet(user, "INR");
            walletService.topUp(wallet.walletId(), user, new TopUpRequest(INITIAL, TopUpPaymentMethod.UPI, "pg-c" + i));
            users.add(user);
            walletIds.add(wallet.walletId());
        }

        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Throwable> unexpected = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        for (int t = 0; t < THREADS; t++) {
            pool.submit(() -> {
                try {
                    start.await();
                    ThreadLocalRandom rnd = ThreadLocalRandom.current();
                    for (int n = 0; n < TRANSFERS_PER_THREAD; n++) {
                        int from = rnd.nextInt(WALLETS);
                        int to = (from + 1 + rnd.nextInt(WALLETS - 1)) % WALLETS;
                        BigDecimal amount = BigDecimal.valueOf(rnd.nextInt(1, 150));
                        try {
                            walletService.transfer(walletIds.get(from), users.get(from),
                                    new TransferRequest(walletIds.get(to), null, amount, null));
                            succeeded.incrementAndGet();
                        } catch (ApiException business) {
                            rejected.incrementAndGet();
                        }
                    }
                } catch (Throwable ex) {
                    unexpected.add(ex);
                }
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(3, TimeUnit.MINUTES), "transfers did not finish");

        assertTrue(unexpected.isEmpty(), "unexpected errors (deadlock / lost update?): " + unexpected);
        assertTrue(succeeded.get() > 0);

        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < WALLETS; i++) {
            BigDecimal balance = walletService.getWallet(walletIds.get(i), users.get(i)).balance();
            assertTrue(balance.signum() >= 0, "wallet went negative");
            total = total.add(balance);
        }
        assertEquals(0, INITIAL.multiply(BigDecimal.valueOf(WALLETS)).compareTo(total),
                "total customer balance must be conserved");
        assertEquals(0, postingRepository.sumAll(Direction.DEBIT).compareTo(postingRepository.sumAll(Direction.CREDIT)));
    }
}
