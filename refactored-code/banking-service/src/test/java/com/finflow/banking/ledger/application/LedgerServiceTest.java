package com.finflow.banking.ledger.application;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.account.persistence.AccountLocker;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.customer.CustomerStatusService;
import com.finflow.banking.ledger.domain.Channel;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalEntry;
import com.finflow.banking.ledger.domain.JournalStatus;
import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.ledger.domain.LedgerPosting;
import com.finflow.banking.ledger.persistence.JournalEntryRepository;
import com.finflow.banking.ledger.persistence.LedgerPostingRepository;
import com.finflow.banking.messaging.EventTypes;
import com.finflow.banking.messaging.outbox.OutboxService;
import com.finflow.banking.support.TestAccounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LedgerServiceTest {

    private static final long CASH = 1L;
    private static final long CLEARING = 2L;
    private static final long SAVINGS = 10L;
    private static final long CURRENT = 20L;
    private static final long OWNER = 42L;

    private final Map<Long, Account> store = new HashMap<>();
    private final Map<String, JournalEntry> journalsById = new HashMap<>();

    private AccountLocker locker;
    private JournalEntryRepository journals;
    private LedgerPostingRepository postings;
    private CustomerStatusService customerStatus;
    private OutboxService outbox;
    private LedgerService ledger;

    @BeforeEach
    void setUp() {
        store.put(CASH, TestAccounts.gl(CASH, "CASH_VAULT", Direction.DEBIT));
        store.put(CLEARING, TestAccounts.gl(CLEARING, "EXTERNAL_CLEARING", Direction.CREDIT));
        store.put(SAVINGS, TestAccounts.customer(SAVINGS, AccountType.SAVINGS, OWNER, "1000", "0"));
        store.put(CURRENT, TestAccounts.customer(CURRENT, AccountType.CURRENT, OWNER, "0", "500"));

        locker = mock(AccountLocker.class);
        when(locker.lock(anyLong())).thenAnswer(inv -> store.get(inv.<Long>getArgument(0)));
        journals = mock(JournalEntryRepository.class);
        when(journals.save(any(JournalEntry.class))).thenAnswer(inv -> {
            JournalEntry j = inv.getArgument(0);
            journalsById.put(j.getId(), j);
            return j;
        });
        when(journals.lockById(anyString())).thenAnswer(inv -> Optional.ofNullable(journalsById.get(inv.<String>getArgument(0))));
        postings = mock(LedgerPostingRepository.class);
        customerStatus = mock(CustomerStatusService.class);
        outbox = mock(OutboxService.class);

        BankingProperties properties = new BankingProperties(ZoneId.of("Asia/Kolkata"), "INR",
                new BankingProperties.Product(new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("50000"), new BigDecimal("200000")),
                new BankingProperties.Product(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("200000"), new BigDecimal("1000000")),
                new BigDecimal("2000"), new BigDecimal("200000"), 366, 5000, List.of("ACTIVE"),
                List.of("BLOCKED", "SUSPENDED"), new BankingProperties.External(30, "FAIL", false));
        Clock clock = Clock.fixed(TestAccounts.NOW, ZoneOffset.UTC);
        DailyLimitService limits = new DailyLimitService(postings, properties, clock);
        ledger = new LedgerService(locker, journals, limits, customerStatus, outbox, properties, clock);
    }

    @Test
    void depositAndWithdrawalKeepLedgerBalanced() {
        JournalEntry deposit = ledger.post(deposit(SAVINGS, "5000"));
        JournalEntry withdrawal = ledger.post(withdrawal(SAVINGS, "1500"));

        assertBalanced(deposit);
        assertBalanced(withdrawal);
        assertThat(store.get(SAVINGS).getLedgerBalance()).isEqualByComparingTo("3500");
        assertThat(store.get(SAVINGS).getAvailableBalance()).isEqualByComparingTo("3500");
        assertThat(store.get(CASH).getLedgerBalance()).isEqualByComparingTo("3500");
        assertThat(postingFor(withdrawal, SAVINGS).getBalanceAfter()).isEqualByComparingTo("3500");
        assertThat(postingFor(deposit, SAVINGS).getBalanceAfter()).isEqualByComparingTo("5000");
        assertGlobalInvariant();
    }

    @Test
    void unbalancedJournalIsRejectedWithoutTouchingBalances() {
        JournalRequest request = JournalRequest.of(JournalType.DEPOSIT, "REF-1", null, Channel.BRANCH_CASH, "INR", null,
                "user:1", List.of(PostingInstruction.debit(CASH, new BigDecimal("100")),
                        PostingInstruction.credit(SAVINGS, new BigDecimal("99.99"))));

        assertThatThrownBy(() -> ledger.post(request))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("UNBALANCED_JOURNAL");
        assertThat(store.get(SAVINGS).getLedgerBalance()).isEqualByComparingTo("0");
        verify(locker, never()).lock(anyLong());
        verify(journals, never()).save(any());
    }

    @Test
    void savingsMinimumBalanceIsEnforcedOnWithdrawals() {
        ledger.post(deposit(SAVINGS, "5000"));

        assertThatThrownBy(() -> ledger.post(withdrawal(SAVINGS, "4000.0001")))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(store.get(SAVINGS).getLedgerBalance()).isEqualByComparingTo("5000");

        ledger.post(withdrawal(SAVINGS, "4000"));
        assertThat(store.get(SAVINGS).getAvailableBalance()).isEqualByComparingTo("1000");
    }

    @Test
    void currentAccountMayUseOverdraftButNotBeyondLimit() {
        ledger.post(withdrawal(CURRENT, "400"));
        assertThat(store.get(CURRENT).getLedgerBalance()).isEqualByComparingTo("-400");

        assertThatThrownBy(() -> ledger.post(withdrawal(CURRENT, "100.01")))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("INSUFFICIENT_FUNDS");
        ledger.post(withdrawal(CURRENT, "100"));
        assertThat(store.get(CURRENT).getLedgerBalance()).isEqualByComparingTo("-500");
    }

    @Test
    void dailyWithdrawalLimitUsesPostingsOfTheBusinessDay() {
        ledger.post(deposit(SAVINGS, "100000"));
        when(postings.sumAmount(eq(SAVINGS), eq(Direction.DEBIT), any(), eq(JournalStatus.POSTED), any(), any()))
                .thenReturn(new BigDecimal("49000"));

        assertThatThrownBy(() -> ledger.post(withdrawal(SAVINGS, "1000.01")))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("DAILY_LIMIT_EXCEEDED");
        ledger.post(withdrawal(SAVINGS, "1000"));
        assertThat(store.get(SAVINGS).getLedgerBalance()).isEqualByComparingTo("99000");
    }

    @Test
    void accountsAreLockedInAscendingIdOrder() {
        ledger.post(JournalRequest.of(JournalType.INTERNAL_TRANSFER, "TRF-1", null, Channel.ONLINE, "INR", null,
                "user:1", List.of(PostingInstruction.debit(CURRENT, new BigDecimal("10"), FundsCheck.STANDARD, LimitCategory.TRANSFER),
                        PostingInstruction.credit(SAVINGS, new BigDecimal("10")))));

        InOrder order = inOrder(locker);
        order.verify(locker).lock(SAVINGS);
        order.verify(locker).lock(CURRENT);
    }

    @Test
    void reversalMirrorsPostingsAndCanOnlyHappenOnce() {
        JournalEntry deposit = ledger.post(deposit(SAVINGS, "2500"));

        JournalEntry reversal = ledger.reverse(deposit.getId(), "keyed twice", "user:9", Channel.BACK_OFFICE,
                FundsCheck.OVERDRAFT_ONLY);

        assertBalanced(reversal);
        assertThat(reversal.getType()).isEqualTo(JournalType.REVERSAL);
        assertThat(reversal.getReversalOf()).isEqualTo(deposit.getId());
        assertThat(deposit.getStatus()).isEqualTo(JournalStatus.REVERSED);
        assertThat(deposit.getReversedBy()).isEqualTo(reversal.getId());
        assertThat(postingFor(reversal, SAVINGS).getDirection()).isEqualTo(Direction.DEBIT);
        assertThat(store.get(SAVINGS).getLedgerBalance()).isEqualByComparingTo("0");
        assertThat(store.get(CASH).getLedgerBalance()).isEqualByComparingTo("0");
        verify(outbox).enqueue(eq(EventTypes.TRANSACTION_REVERSED), eq("ACCOUNT"), eq(String.valueOf(SAVINGS)),
                eq(OWNER), any());

        assertThatThrownBy(() -> ledger.reverse(deposit.getId(), "again", "user:9", Channel.BACK_OFFICE,
                FundsCheck.OVERDRAFT_ONLY))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("ALREADY_REVERSED");
        assertThatThrownBy(() -> ledger.reverse(reversal.getId(), "undo", "user:9", Channel.BACK_OFFICE,
                FundsCheck.OVERDRAFT_ONLY))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("CANNOT_REVERSE_REVERSAL");
        assertGlobalInvariant();
    }

    @Test
    void lowBalanceEventIsEmittedAfterDebit() {
        ledger.post(deposit(SAVINGS, "3000"));
        ledger.post(withdrawal(SAVINGS, "1500"));

        verify(outbox).enqueue(eq(EventTypes.LOW_BALANCE), eq("ACCOUNT"), eq(String.valueOf(SAVINGS)), eq(OWNER), any());
    }

    @Test
    void frozenAccountRejectsDebitsButAcceptsCredits() {
        TestAccounts.setStatus(store.get(SAVINGS), AccountStatus.FROZEN);

        ledger.post(deposit(SAVINGS, "5000"));
        assertThatThrownBy(() -> ledger.post(withdrawal(SAVINGS, "10")))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("ACCOUNT_FROZEN");
    }

    @Test
    void blockedCustomerCannotTransact() {
        doThrow(BankingException.forbidden("CUSTOMER_BLOCKED", "blocked")).when(customerStatus).assertNotBlocked(OWNER);

        assertThatThrownBy(() -> ledger.post(deposit(SAVINGS, "10")))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("CUSTOMER_BLOCKED");
        assertThat(store.get(SAVINGS).getLedgerBalance()).isEqualByComparingTo("0");
    }

    @Test
    void currencyMismatchIsRejected() {
        JournalRequest request = JournalRequest.of(JournalType.DEPOSIT, "REF-USD", null, Channel.BRANCH_CASH, "USD",
                null, "user:1", List.of(PostingInstruction.debit(CASH, BigDecimal.TEN),
                        PostingInstruction.credit(SAVINGS, BigDecimal.TEN)));

        assertThatThrownBy(() -> ledger.post(request))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("CURRENCY_MISMATCH");
    }

    private static JournalRequest deposit(long accountId, String amount) {
        return JournalRequest.of(JournalType.DEPOSIT, "DEP-" + amount, null, Channel.BRANCH_CASH, "INR", null, "user:1",
                List.of(PostingInstruction.debit(CASH, new BigDecimal(amount)),
                        PostingInstruction.credit(accountId, new BigDecimal(amount))));
    }

    private static JournalRequest withdrawal(long accountId, String amount) {
        return JournalRequest.of(JournalType.WITHDRAWAL, "WDL-" + amount, null, Channel.BRANCH_CASH, "INR", null,
                "user:1", List.of(
                        PostingInstruction.debit(accountId, new BigDecimal(amount), FundsCheck.STANDARD, LimitCategory.WITHDRAWAL),
                        PostingInstruction.credit(CASH, new BigDecimal(amount))));
    }

    private static void assertBalanced(JournalEntry journal) {
        assertThat(journal.getPostings()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(journal.totalDebits()).isEqualByComparingTo(journal.totalCredits());
        assertThat(journal.getTotalAmount()).isEqualByComparingTo(journal.totalDebits());
    }

    /** Σ debit-normal balances == Σ credit-normal balances across the whole ledger. */
    private void assertGlobalInvariant() {
        BigDecimal debitSide = store.values().stream().filter(a -> a.getNormalBalance() == Direction.DEBIT)
                .map(Account::getLedgerBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal creditSide = store.values().stream().filter(a -> a.getNormalBalance() == Direction.CREDIT)
                .map(Account::getLedgerBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(debitSide).isEqualByComparingTo(creditSide);
    }

    private static LedgerPosting postingFor(JournalEntry journal, long accountId) {
        return journal.getPostings().stream().filter(p -> p.getAccountId() == accountId).findFirst().orElseThrow();
    }
}
