package com.finflow.wallet.wallet.application;

import com.finflow.wallet.common.CursorPage;
import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.outbox.EventTypes;
import com.finflow.wallet.outbox.OutboxRepository;
import com.finflow.wallet.payment.TopUpPaymentMethod;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.support.TestUsers;
import com.finflow.wallet.wallet.domain.TransactionType;
import com.finflow.wallet.wallet.domain.WalletStatus;
import com.finflow.wallet.wallet.dto.HistoryItem;
import com.finflow.wallet.wallet.dto.TopUpRequest;
import com.finflow.wallet.wallet.dto.TopUpResponse;
import com.finflow.wallet.wallet.dto.TransactionResponse;
import com.finflow.wallet.wallet.dto.TransferRequest;
import com.finflow.wallet.wallet.dto.TransferResponse;
import com.finflow.wallet.wallet.dto.WalletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class WalletServiceTest {

    @Autowired
    private WalletService walletService;
    @Autowired
    private CustomerStatusService customerStatusService;
    @Autowired
    private OutboxRepository outboxRepository;

    private static TopUpRequest topUp(String amount) {
        return new TopUpRequest(new BigDecimal(amount), TopUpPaymentMethod.UPI, "pg-" + amount);
    }

    @Test
    void createWalletStartsAtZeroAndEmitsEvent() {
        WalletResponse wallet = walletService.createWallet(TestUsers.customer(1001L), "inr");
        assertEquals(0, BigDecimal.ZERO.compareTo(wallet.balance()));
        assertEquals("INR", wallet.currency());
        assertTrue(outboxRepository.findByAggregateIdOrderByCreatedAtAsc(String.valueOf(wallet.walletId())).stream()
                .anyMatch(e -> e.getEventType().equals(EventTypes.WALLET_CREATED)));
    }

    @Test
    void oneWalletPerCustomerPerCurrency() {
        AuthenticatedUser user = TestUsers.customer(1002L);
        walletService.createWallet(user, "INR");
        ApiException ex = assertThrows(ApiException.class, () -> walletService.createWallet(user, "INR"));
        assertEquals("WALLET_ALREADY_EXISTS", ex.getCode());
        WalletResponse usd = walletService.createWallet(user, "USD");
        assertEquals("USD", usd.currency());
        assertEquals(2, walletService.listWallets(user, null).size());
    }

    @Test
    void topUpCreditsWalletViaSimulatedProvider() {
        AuthenticatedUser user = TestUsers.customer(1099L);
        WalletResponse wallet = walletService.createWallet(user, "INR");
        TopUpResponse topUp = walletService.topUp(wallet.walletId(), user, topUp("250.00"));
        assertFalse(topUp.replayed());
        assertEquals(0, new BigDecimal("250.00").compareTo(topUp.balanceAfter()));
        assertTrue(topUp.paymentProviderReference().startsWith("sim-"));
    }

    @Test
    void declinedTopUpDoesNotCredit() {
        AuthenticatedUser user = TestUsers.customer(1098L);
        WalletResponse wallet = walletService.createWallet(user, "INR");
        ApiException ex = assertThrows(ApiException.class, () -> walletService.topUp(wallet.walletId(), user,
                new TopUpRequest(new BigDecimal("10.00"), TopUpPaymentMethod.CARD, "decline-me")));
        assertEquals("TOP_UP_DECLINED", ex.getCode());
    }

    @Test
    void legacyWithdrawAndDepositKeepCommerceShape() {
        AuthenticatedUser user = TestUsers.customer(1005L);
        WalletResponse wallet = walletService.createWallet(user, "INR");
        walletService.topUp(wallet.walletId(), user, topUp("200.00"));

        TransactionResponse withdraw = walletService.legacyWithdraw(wallet.walletId(), user, new BigDecimal("50.00"), "commerce-pay-1");
        assertEquals(TransactionType.WITHDRAW, withdraw.type());
        assertEquals(wallet.walletId(), withdraw.walletId());
        assertEquals(0, new BigDecimal("150.00").compareTo(withdraw.balanceAfter()));

        TransactionResponse deposit = walletService.legacyDeposit(wallet.walletId(), user, new BigDecimal("50.00"), "commerce-refund-1");
        assertEquals(TransactionType.DEPOSIT, deposit.type());
        assertEquals(0, new BigDecimal("200.00").compareTo(deposit.balanceAfter()));
    }

    @Test
    void withdrawFailsWhenInsufficientBalance() {
        AuthenticatedUser user = TestUsers.customer(1006L);
        WalletResponse wallet = walletService.createWallet(user, "INR");
        walletService.topUp(wallet.walletId(), user, topUp("20.00"));
        ApiException ex = assertThrows(ApiException.class,
                () -> walletService.legacyWithdraw(wallet.walletId(), user, new BigDecimal("50.00"), "wd-fail"));
        assertEquals("INSUFFICIENT_BALANCE", ex.getCode());
        assertEquals(422, ex.getStatus().value());
    }

    @Test
    void transferByWalletIdAndByRecipientUserId() {
        AuthenticatedUser alice = TestUsers.customer(2001L);
        AuthenticatedUser bob = TestUsers.customer(2002L);
        WalletResponse from = walletService.createWallet(alice, "INR");
        WalletResponse to = walletService.createWallet(bob, "INR");
        walletService.topUp(from.walletId(), alice, topUp("300.00"));

        TransferResponse byId = walletService.transfer(from.walletId(), alice,
                new TransferRequest(to.walletId(), null, new BigDecimal("100.00"), null));
        assertEquals(0, new BigDecimal("200.00").compareTo(byId.fromBalanceAfter()));
        assertEquals(0, new BigDecimal("100.00").compareTo(byId.toBalanceAfter()));

        TransferResponse byUser = walletService.transfer(from.walletId(), alice,
                new TransferRequest(null, 2002L, new BigDecimal("50.00"), "dinner"));
        assertEquals(to.walletId(), byUser.toWalletId());
        assertEquals(0, new BigDecimal("150.00").compareTo(walletService.getWallet(to.walletId(), bob).balance()));
    }

    @Test
    void transferRejectsDifferentCurrencyAndNonOwner() {
        AuthenticatedUser alice = TestUsers.customer(2005L);
        AuthenticatedUser bob = TestUsers.customer(2006L);
        WalletResponse inr = walletService.createWallet(alice, "INR");
        WalletResponse usd = walletService.createWallet(bob, "USD");
        walletService.topUp(inr.walletId(), alice, topUp("50.00"));

        ApiException fx = assertThrows(ApiException.class, () -> walletService.transfer(inr.walletId(), alice,
                new TransferRequest(usd.walletId(), null, new BigDecimal("10.00"), null)));
        assertEquals("CURRENCY_MISMATCH", fx.getCode());

        ApiException steal = assertThrows(ApiException.class, () -> walletService.transfer(inr.walletId(), bob,
                new TransferRequest(usd.walletId(), null, new BigDecimal("10.00"), null)));
        assertEquals("FORBIDDEN", steal.getCode());
    }

    @Test
    void restrictedKycCustomerHitsLowerLimits() {
        AuthenticatedUser user = TestUsers.restrictedCustomer(2010L);
        WalletResponse wallet = walletService.createWallet(user, "INR");
        ApiException ex = assertThrows(ApiException.class,
                () -> walletService.topUp(wallet.walletId(), user, topUp("10000.01")));
        assertEquals("PER_TRANSACTION_LIMIT_EXCEEDED", ex.getCode());
        assertEquals("RESTRICTED", walletService.limits(wallet.walletId(), user).tier());
    }

    @Test
    void freezeBlocksDebitsButAllowsCredits() {
        AuthenticatedUser user = TestUsers.customer(3001L);
        WalletResponse wallet = walletService.createWallet(user, "INR");
        walletService.topUp(wallet.walletId(), user, topUp("100.00"));
        walletService.freeze(wallet.walletId(), TestUsers.employee(9L), "investigation");

        assertEquals(WalletStatus.FROZEN, walletService.getWallet(wallet.walletId(), user).status());
        ApiException ex = assertThrows(ApiException.class,
                () -> walletService.legacyWithdraw(wallet.walletId(), user, new BigDecimal("10.00"), "wd-frozen"));
        assertEquals("WALLET_FROZEN", ex.getCode());

        TransactionResponse credit = walletService.legacyDeposit(wallet.walletId(), user, new BigDecimal("5.00"), "dep-frozen");
        assertEquals(0, new BigDecimal("105.00").compareTo(credit.balanceAfter()));

        walletService.unfreeze(wallet.walletId(), TestUsers.employee(9L));
        walletService.legacyWithdraw(wallet.walletId(), user, new BigDecimal("10.00"), "wd-after");
    }

    @Test
    void customerBlockedEventAutoFreezesAllWalletsOnce() {
        AuthenticatedUser user = TestUsers.customer(3002L);
        WalletResponse inr = walletService.createWallet(user, "INR");
        WalletResponse usd = walletService.createWallet(user, "USD");

        assertTrue(customerStatusService.onStatusChanged("evt-block-3002", 3002L, "BLOCKED"));
        assertFalse(customerStatusService.onStatusChanged("evt-block-3002", 3002L, "BLOCKED"));

        assertEquals(WalletStatus.FROZEN, walletService.getWallet(inr.walletId(), user).status());
        assertEquals(WalletStatus.FROZEN, walletService.getWallet(usd.walletId(), user).status());
        assertEquals("CUSTOMER_BLOCKED", walletService.getWallet(inr.walletId(), user).frozenReason());
    }

    @Test
    void historyIsCursorPaginatedWithoutGapsOrDuplicates() {
        AuthenticatedUser user = TestUsers.customer(4001L);
        WalletResponse wallet = walletService.createWallet(user, "INR");
        for (int i = 1; i <= 5; i++) {
            walletService.topUp(wallet.walletId(), user, new TopUpRequest(new BigDecimal(i + ".00"), TopUpPaymentMethod.UPI, "pg-h" + i));
        }
        Set<Long> seen = new HashSet<>();
        CursorPage<HistoryItem> page = walletService.history(wallet.walletId(), user, 2, null);
        int pages = 0;
        while (true) {
            pages++;
            page.items().forEach(item -> assertTrue(seen.add(item.postingId())));
            if (!page.hasMore()) {
                assertNull(page.nextCursor());
                break;
            }
            page = walletService.history(wallet.walletId(), user, 2, page.nextCursor());
        }
        assertEquals(5, seen.size());
        assertEquals(3, pages);
    }

    @Test
    void otherCustomersCannotReadWalletButEmployeeCan() {
        AuthenticatedUser owner = TestUsers.customer(4002L);
        WalletResponse wallet = walletService.createWallet(owner, "INR");
        ApiException ex = assertThrows(ApiException.class,
                () -> walletService.getWallet(wallet.walletId(), TestUsers.customer(4003L)));
        assertEquals("FORBIDDEN", ex.getCode());
        assertEquals(wallet.walletId(), walletService.getWallet(wallet.walletId(), TestUsers.employee(1L)).walletId());
    }
}
