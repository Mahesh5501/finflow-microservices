package com.finflow.banking.ledger.application;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.persistence.AccountLocker;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.common.Masking;
import com.finflow.banking.common.Money;
import com.finflow.banking.common.web.CorrelationIdFilter;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.customer.CustomerStatusService;
import com.finflow.banking.ledger.domain.Channel;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalEntry;
import com.finflow.banking.ledger.domain.JournalStatus;
import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.ledger.domain.LedgerPosting;
import com.finflow.banking.ledger.persistence.JournalEntryRepository;
import com.finflow.banking.messaging.EventTypes;
import com.finflow.banking.messaging.outbox.OutboxService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The only component that mutates balances. {@link #post} validates Σdebit = Σcredit, locks every touched account
 * with SELECT ... FOR UPDATE in ascending id order (deadlock avoidance), checks status / customer status / funds /
 * daily limits against the locked state, then applies postings, records {@code balance_after} and writes outbox
 * events - all in one transaction.
 */
@Service
public class LedgerService {

    public static final String ACCOUNT_AGGREGATE = "ACCOUNT";

    private final AccountLocker accountLocker;
    private final JournalEntryRepository journals;
    private final DailyLimitService dailyLimits;
    private final CustomerStatusService customerStatus;
    private final OutboxService outbox;
    private final BankingProperties properties;
    private final Clock clock;

    public LedgerService(AccountLocker accountLocker, JournalEntryRepository journals, DailyLimitService dailyLimits,
                         CustomerStatusService customerStatus, OutboxService outbox, BankingProperties properties,
                         Clock clock) {
        this.accountLocker = accountLocker;
        this.journals = journals;
        this.dailyLimits = dailyLimits;
        this.customerStatus = customerStatus;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public JournalEntry post(JournalRequest request) {
        return doPost(request).journal();
    }

    private record PostResult(JournalEntry journal, Map<Long, Account> accounts) {
    }

    private PostResult doPost(JournalRequest request) {
        BigDecimal total = validateShape(request);

        Map<Long, Account> locked = new TreeMap<>();
        request.postings().stream()
                .map(PostingInstruction::accountId)
                .distinct()
                .sorted()
                .forEach(id -> locked.put(id, accountLocker.lock(id)));

        validateAgainstLockedState(request, locked);

        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        JournalEntry journal = new JournalEntry(request.type(), request.reference(), request.narrative(),
                request.channel(), request.currency(), total, request.idempotencyKey(), request.reversalOf(),
                request.createdBy(), CorrelationIdFilter.current(), now);
        for (PostingInstruction instruction : request.postings()) {
            Account account = locked.get(instruction.accountId());
            BigDecimal amount = Money.of(instruction.amount());
            BigDecimal balanceAfter = account.applyPosting(instruction.direction(), amount, now);
            journal.addPosting(account.getId(), instruction.direction(), amount, balanceAfter);
        }
        if (journal.totalDebits().compareTo(journal.totalCredits()) != 0) {
            throw new IllegalStateException("Ledger invariant violated: debits != credits");
        }
        JournalEntry saved = journals.save(journal);
        publishPostingEvents(saved, locked);
        return new PostResult(saved, locked);
    }

    /**
     * Posts a reversing journal (every posting mirrored) and marks the original REVERSED. The original row is
     * locked first, and {@code reversal_of} is unique, so a journal can be reversed at most once. Reversals are
     * bank-authorised corrections, so account/customer status checks are bypassed (CLOSED still blocks).
     */
    @Transactional
    public JournalEntry reverse(String originalJournalId, String reason, String actor, Channel channel,
                                FundsCheck debitCheck) {
        JournalEntry original = journals.lockById(originalJournalId)
                .orElseThrow(() -> BankingException.notFound("TRANSACTION_NOT_FOUND", "Transaction not found"));
        if (original.getStatus() == JournalStatus.REVERSED) {
            throw BankingException.conflict("ALREADY_REVERSED", "Transaction has already been reversed");
        }
        if (original.getReversalOf() != null) {
            throw BankingException.conflict("CANNOT_REVERSE_REVERSAL", "A reversal cannot itself be reversed");
        }
        List<PostingInstruction> mirrored = new ArrayList<>();
        for (LedgerPosting posting : original.getPostings()) {
            Direction opposite = posting.getDirection().opposite();
            mirrored.add(opposite == Direction.DEBIT
                    ? PostingInstruction.debit(posting.getAccountId(), posting.getAmount(), debitCheck, LimitCategory.NONE)
                    : PostingInstruction.credit(posting.getAccountId(), posting.getAmount()));
        }
        JournalRequest request = new JournalRequest(JournalType.REVERSAL, "REV-" + original.getId(), reason,
                channel, original.getCurrency(), null, actor, original.getId(), true, mirrored);
        PostResult result = doPost(request);
        JournalEntry reversal = result.journal();
        original.markReversed(reversal.getId());

        Account owner = result.accounts().values().stream()
                .filter(Account::isCustomerAccount)
                .findFirst()
                .orElse(null);
        Long ownerAccountId = owner == null ? null : owner.getId();
        Long ownerUserId = owner == null ? null : owner.getCustomerUserId();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("transactionId", reversal.getId());
        payload.put("originalTransactionId", original.getId());
        payload.put("amount", original.getTotalAmount());
        payload.put("currency", original.getCurrency());
        payload.put("reason", reason);
        outbox.enqueue(EventTypes.TRANSACTION_REVERSED, ACCOUNT_AGGREGATE,
                ownerAccountId == null ? original.getId() : String.valueOf(ownerAccountId), ownerUserId, payload);
        return reversal;
    }

    private BigDecimal validateShape(JournalRequest request) {
        if (request.type() == null || request.channel() == null || request.currency() == null
                || request.reference() == null || request.createdBy() == null) {
            throw new IllegalArgumentException("Journal type, channel, currency, reference and createdBy are required");
        }
        if (request.postings().size() < 2) {
            throw new IllegalArgumentException("A journal requires at least two postings");
        }
        BigDecimal debits = BigDecimal.ZERO;
        BigDecimal credits = BigDecimal.ZERO;
        for (PostingInstruction p : request.postings()) {
            if (p.accountId() == null || p.direction() == null || p.amount() == null || p.amount().signum() <= 0) {
                throw new IllegalArgumentException("Every posting needs an account, a direction and a positive amount");
            }
            BigDecimal amount = Money.of(p.amount());
            if (p.direction() == Direction.DEBIT) {
                debits = debits.add(amount);
            } else {
                credits = credits.add(amount);
            }
        }
        if (debits.compareTo(credits) != 0) {
            throw BankingException.unprocessable("UNBALANCED_JOURNAL", "Sum of debits must equal sum of credits");
        }
        return Money.of(debits);
    }

    private void validateAgainstLockedState(JournalRequest request, Map<Long, Account> locked) {
        Map<Long, BigDecimal> netDelta = new LinkedHashMap<>();
        Map<Long, FundsCheck> strictestCheck = new LinkedHashMap<>();
        Map<Long, Map<LimitCategory, BigDecimal>> limitUsage = new LinkedHashMap<>();

        for (PostingInstruction p : request.postings()) {
            Account account = locked.get(p.accountId());
            BigDecimal amount = Money.of(p.amount());
            if (!account.getCurrency().equals(request.currency())) {
                throw BankingException.unprocessable("CURRENCY_MISMATCH", "Account currency does not match transaction");
            }
            assertStatusAllows(account, p.direction(), request.systemPosting());
            netDelta.merge(account.getId(), account.signedDelta(p.direction(), amount), BigDecimal::add);
            if (p.direction() == Direction.DEBIT) {
                FundsCheck check = p.fundsCheck() == null ? FundsCheck.NONE : p.fundsCheck();
                strictestCheck.merge(account.getId(), check, LedgerService::stricter);
                LimitCategory category = p.limitCategory() == null ? LimitCategory.NONE : p.limitCategory();
                if (category != LimitCategory.NONE) {
                    limitUsage.computeIfAbsent(account.getId(), k -> new EnumMap<>(LimitCategory.class))
                            .merge(category, amount, BigDecimal::add);
                }
            }
        }

        if (!request.systemPosting()) {
            locked.values().stream()
                    .filter(Account::isCustomerAccount)
                    .map(Account::getCustomerUserId)
                    .distinct()
                    .forEach(customerStatus::assertNotBlocked);
        }

        for (Map.Entry<Long, BigDecimal> entry : netDelta.entrySet()) {
            Account account = locked.get(entry.getKey());
            FundsCheck check = strictestCheck.getOrDefault(account.getId(), FundsCheck.NONE);
            if (!account.isCustomerAccount() || check == FundsCheck.NONE || entry.getValue().signum() >= 0) {
                continue;
            }
            BigDecimal floor = floor(account, check);
            if (account.getAvailableBalance().add(entry.getValue()).compareTo(floor) < 0) {
                throw BankingException.unprocessable("INSUFFICIENT_FUNDS",
                        account.getMinimumBalance().signum() > 0 && check == FundsCheck.STANDARD
                                ? "Insufficient available balance (minimum balance must be maintained)"
                                : "Insufficient available balance");
            }
        }

        for (Map.Entry<Long, Map<LimitCategory, BigDecimal>> entry : limitUsage.entrySet()) {
            Account account = locked.get(entry.getKey());
            entry.getValue().forEach((category, amount) -> dailyLimits.assertWithinLimit(account, category, amount));
        }
    }

    static BigDecimal floor(Account account, FundsCheck check) {
        return switch (check) {
            case STANDARD -> account.getMinimumBalance().subtract(account.getOverdraftLimit());
            case OVERDRAFT_ONLY -> account.getOverdraftLimit().negate();
            case NONE -> null;
        };
    }

    private static FundsCheck stricter(FundsCheck a, FundsCheck b) {
        return a.ordinal() <= b.ordinal() ? a : b;
    }

    private static void assertStatusAllows(Account account, Direction direction, boolean systemPosting) {
        AccountStatus status = account.getStatus();
        if (status == AccountStatus.CLOSED) {
            throw BankingException.unprocessable("ACCOUNT_CLOSED", "Account is closed");
        }
        if (systemPosting || account.isGl() || status == AccountStatus.ACTIVE) {
            return;
        }
        if (status == AccountStatus.FROZEN) {
            if (direction == Direction.DEBIT) {
                throw BankingException.unprocessable("ACCOUNT_FROZEN", "Account is frozen for debits");
            }
            return;
        }
        if (status == AccountStatus.SUSPENDED) {
            throw BankingException.unprocessable("ACCOUNT_SUSPENDED", "Account is suspended");
        }
        throw BankingException.unprocessable("ACCOUNT_NOT_ACTIVE", "Account is not active");
    }

    private void publishPostingEvents(JournalEntry journal, Map<Long, Account> locked) {
        Map<Long, Boolean> netDebited = new LinkedHashMap<>();
        for (LedgerPosting posting : journal.getPostings()) {
            Account account = locked.get(posting.getAccountId());
            if (!account.isCustomerAccount()) {
                continue;
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("transactionId", journal.getId());
            payload.put("accountId", account.getId());
            payload.put("type", journal.getType().name());
            payload.put("direction", posting.getDirection().name());
            payload.put("amount", posting.getAmount());
            payload.put("currency", posting.getCurrency());
            payload.put("balanceAfter", posting.getBalanceAfter());
            payload.put("reference", journal.getReference());
            payload.put("accountNumberMasked", Masking.account(account.getAccountNumber()));
            outbox.enqueue(EventTypes.TRANSACTION_POSTED, ACCOUNT_AGGREGATE, String.valueOf(account.getId()),
                    account.getCustomerUserId(), payload);
            if (posting.getDirection() == Direction.DEBIT) {
                netDebited.put(account.getId(), Boolean.TRUE);
            }
        }
        for (Long accountId : netDebited.keySet()) {
            Account account = locked.get(accountId);
            BigDecimal threshold = account.getMinimumBalance().max(Money.of(properties.lowBalanceThreshold()));
            if (account.getAvailableBalance().compareTo(threshold) < 0) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("accountId", account.getId());
                payload.put("availableBalance", account.getAvailableBalance());
                payload.put("minimumBalance", account.getMinimumBalance());
                payload.put("threshold", threshold);
                payload.put("currency", account.getCurrency());
                outbox.enqueue(EventTypes.LOW_BALANCE, ACCOUNT_AGGREGATE, String.valueOf(account.getId()),
                        account.getCustomerUserId(), payload);
            }
        }
    }
}
