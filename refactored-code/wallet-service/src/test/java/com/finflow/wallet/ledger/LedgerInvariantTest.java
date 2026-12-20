package com.finflow.wallet.ledger;

import com.finflow.wallet.merchant.MerchantPaymentService;
import com.finflow.wallet.merchant.dto.CaptureRequest;
import com.finflow.wallet.merchant.dto.RefundRequest;
import com.finflow.wallet.payment.TopUpPaymentMethod;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.support.TestUsers;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.domain.Direction;
import com.finflow.wallet.wallet.domain.Wallet;
import com.finflow.wallet.wallet.dto.TopUpRequest;
import com.finflow.wallet.wallet.dto.TransferRequest;
import com.finflow.wallet.wallet.dto.WalletResponse;
import com.finflow.wallet.wallet.persistence.WalletRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * After a mix of top-up, P2P, capture and refund: every journal nets to zero, Σdebit = Σcredit overall,
 * each account's balance equals its last {@code balance_after}, and debit-normal = credit-normal totals.
 */
@SpringBootTest
@Transactional
class LedgerInvariantTest {

    @Autowired
    private WalletService walletService;
    @Autowired
    private MerchantPaymentService paymentService;
    @Autowired
    private LedgerService ledgerService;
    @Autowired
    private PostingRepository postingRepository;
    @Autowired
    private JournalRepository journalRepository;
    @Autowired
    private WalletRepository walletRepository;

    @Test
    void mixedFlowsKeepLedgerBalanced() {
        AuthenticatedUser alice = TestUsers.customer(91001L);
        AuthenticatedUser bob = TestUsers.customer(91002L);
        WalletResponse a = walletService.createWallet(alice, "INR");
        WalletResponse b = walletService.createWallet(bob, "INR");

        walletService.topUp(a.walletId(), alice, new TopUpRequest(new BigDecimal("500.00"), TopUpPaymentMethod.UPI, "pg-1"));
        walletService.transfer(a.walletId(), alice, new TransferRequest(b.walletId(), null, new BigDecimal("120.00"), "rent"));
        paymentService.capture(b.walletId(), bob, new CaptureRequest("ORD-INV-1", new BigDecimal("100.00"), 7L, "shoes"));
        paymentService.refund("ORD-INV-1", bob, new RefundRequest(new BigDecimal("40.00"), "size", null), "rf-1");

        assertEquals(0, postingRepository.sumAll(Direction.DEBIT).compareTo(postingRepository.sumAll(Direction.CREDIT)));
        for (JournalEntry journal : journalRepository.findAll()) {
            assertEquals(0, postingRepository.netForJournal(journal.getId()).signum(),
                    "journal " + journal.getId() + " must net to zero");
        }

        BigDecimal debitNormal = BigDecimal.ZERO;
        BigDecimal creditNormal = BigDecimal.ZERO;
        for (Wallet account : walletRepository.findAll()) {
            List<Posting> latest = postingRepository.findFirstPage(account.getId(), org.springframework.data.domain.PageRequest.of(0, 1));
            if (!latest.isEmpty()) {
                assertEquals(0, latest.get(0).getBalanceAfter().compareTo(account.getBalance()),
                        "account " + account.getId() + " balance must equal last balance_after");
            }
            if (account.getNormalSide() == Direction.DEBIT) {
                debitNormal = debitNormal.add(account.getBalance());
            } else {
                creditNormal = creditNormal.add(account.getBalance());
            }
        }
        assertEquals(0, debitNormal.compareTo(creditNormal));

        assertEquals(0, new BigDecimal("380.00").compareTo(walletService.getWallet(a.walletId(), alice).balance()));
        assertEquals(0, new BigDecimal("60.00").compareTo(walletService.getWallet(b.walletId(), bob).balance()));
    }

    @Test
    void ledgerRejectsUnbalancedDraftBeforeTouchingBalances() {
        AuthenticatedUser carol = TestUsers.customer(91003L);
        WalletResponse c = walletService.createWallet(carol, "INR");
        JournalDraft bad = JournalDraft.of(JournalType.TOP_UP, "INR", "bad", null, "test")
                .debit(ledgerService.systemAccountId(com.finflow.wallet.wallet.domain.SystemAccount.TOPUP_CLEARING, "INR"),
                        new BigDecimal("10.00"))
                .credit(c.walletId(), new BigDecimal("11.00"));
        assertThrows(IllegalStateException.class, () -> ledgerService.post(bad));
        assertEquals(0, BigDecimal.ZERO.compareTo(walletService.getWallet(c.walletId(), carol).balance()));
    }
}
