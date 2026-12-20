package com.finflow.banking.transaction.application;

import com.finflow.banking.account.application.AccountService;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.persistence.AccountRepository;
import com.finflow.banking.audit.AuditService;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.common.Masking;
import com.finflow.banking.common.Money;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.customer.CustomerStatusService;
import com.finflow.banking.idempotency.IdempotencyService;
import com.finflow.banking.idempotency.IdempotentResult;
import com.finflow.banking.ledger.application.FundsCheck;
import com.finflow.banking.ledger.application.GlAccounts;
import com.finflow.banking.ledger.application.GlCode;
import com.finflow.banking.ledger.application.JournalRequest;
import com.finflow.banking.ledger.application.LedgerService;
import com.finflow.banking.ledger.application.LimitCategory;
import com.finflow.banking.ledger.application.PostingInstruction;
import com.finflow.banking.ledger.domain.Channel;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalEntry;
import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.ledger.domain.LedgerPosting;
import com.finflow.banking.ledger.persistence.JournalEntryRepository;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.transaction.api.dto.TransactionDtos.DepositRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ExternalTransferRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ExternalTransferResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.JournalResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.PostingView;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ReversalRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.TransactionResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.TransferRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.WithdrawalRequest;
import com.finflow.banking.transaction.domain.ExternalTransfer;
import com.finflow.banking.transaction.persistence.ExternalTransferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Customer/employee money movement. Every operation runs through {@link IdempotencyService} (one transaction per
 * request including the idempotency row) and writes audit_log for success and failure.
 */
@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);
    private static final String RESOURCE = "TRANSACTION";
    private static final int CREATED = 201;

    private final AccountService accountService;
    private final AccountRepository accounts;
    private final LedgerService ledger;
    private final GlAccounts glAccounts;
    private final JournalEntryRepository journals;
    private final ExternalTransferRepository externalTransfers;
    private final IdempotencyService idempotency;
    private final CustomerStatusService customerStatus;
    private final AuditService audit;
    private final BankingProperties properties;
    private final Clock clock;

    public TransactionService(AccountService accountService, AccountRepository accounts, LedgerService ledger,
                              GlAccounts glAccounts, JournalEntryRepository journals,
                              ExternalTransferRepository externalTransfers, IdempotencyService idempotency,
                              CustomerStatusService customerStatus, AuditService audit, BankingProperties properties,
                              Clock clock) {
        this.accountService = accountService;
        this.accounts = accounts;
        this.ledger = ledger;
        this.glAccounts = glAccounts;
        this.journals = journals;
        this.externalTransfers = externalTransfers;
        this.idempotency = idempotency;
        this.customerStatus = customerStatus;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    public IdempotentResult<TransactionResponse> deposit(AuthenticatedUser caller, String key, DepositRequest request) {
        return moneyOperation(caller, key, "DEPOSIT", request, TransactionResponse.class,
                () -> doDeposit(caller, key, request), TransactionResponse::transactionId);
    }

    public IdempotentResult<TransactionResponse> withdraw(AuthenticatedUser caller, String key, WithdrawalRequest request) {
        return moneyOperation(caller, key, "WITHDRAWAL", request, TransactionResponse.class,
                () -> doWithdraw(caller, key, request), TransactionResponse::transactionId);
    }

    public IdempotentResult<TransactionResponse> transfer(AuthenticatedUser caller, String key, TransferRequest request) {
        return moneyOperation(caller, key, "INTERNAL_TRANSFER", request, TransactionResponse.class,
                () -> doTransfer(caller, key, request), TransactionResponse::transactionId);
    }

    public IdempotentResult<ExternalTransferResponse> externalTransfer(AuthenticatedUser caller, String key,
                                                                       ExternalTransferRequest request) {
        return moneyOperation(caller, key, "EXTERNAL_TRANSFER", request, ExternalTransferResponse.class,
                () -> doExternalTransfer(caller, key, request), ExternalTransferResponse::transferId);
    }

    public IdempotentResult<JournalResponse> reverse(AuthenticatedUser caller, String key, String journalId,
                                                     ReversalRequest request) {
        if (!caller.canManageAccounts()) {
            throw BankingException.forbidden("FORBIDDEN", "accounts:manage permission required");
        }
        record ReversalCommand(String journalId, String reason) {
        }
        return moneyOperation(caller, key, "REVERSAL", new ReversalCommand(journalId, request.reason()),
                JournalResponse.class, () -> doReverse(caller, journalId, request), JournalResponse::transactionId);
    }

    @Transactional(readOnly = true)
    public JournalResponse getTransaction(AuthenticatedUser caller, String journalId) {
        JournalEntry journal = journals.findWithPostings(journalId)
                .orElseThrow(() -> BankingException.notFound("TRANSACTION_NOT_FOUND", "Transaction not found"));
        Map<Long, Account> involved = accounts.findAllById(journal.getPostings().stream()
                        .map(LedgerPosting::getAccountId).distinct().toList())
                .stream().collect(Collectors.toMap(Account::getId, Function.identity()));
        boolean staff = caller.canManageAccounts();
        boolean participant = involved.values().stream().anyMatch(a -> a.isOwnedBy(caller.userId()));
        if (!staff && !participant) {
            throw BankingException.notFound("TRANSACTION_NOT_FOUND", "Transaction not found");
        }
        return toJournalResponse(journal, involved, caller);
    }

    @Transactional(readOnly = true)
    public ExternalTransferResponse getExternalTransfer(AuthenticatedUser caller, String transferId) {
        ExternalTransfer transfer = externalTransfers.findById(transferId)
                .orElseThrow(() -> BankingException.notFound("TRANSFER_NOT_FOUND", "External transfer not found"));
        Account account = accounts.findById(transfer.getAccountId()).orElseThrow();
        if (!caller.canManageAccounts() && !account.isOwnedBy(caller.userId())) {
            throw BankingException.notFound("TRANSFER_NOT_FOUND", "External transfer not found");
        }
        return toExternalResponse(transfer, account, null);
    }

    // ---------------------------------------------------------------- operations (run inside idempotency tx)

    private TransactionResponse doDeposit(AuthenticatedUser caller, String key, DepositRequest request) {
        Account account = ownedOrStaff(caller, request.accountNumber());
        BigDecimal amount = Money.positive(request.amount(), "amount");
        String currency = currency(account, request.currency());
        boolean staff = caller.canManageAccounts();
        if (!staff && amount.compareTo(properties.selfDepositMax()) > 0) {
            throw BankingException.unprocessable("SELF_DEPOSIT_LIMIT_EXCEEDED",
                    "Simulated self-service deposits are limited to " + Money.of(properties.selfDepositMax()).toPlainString());
        }
        Channel channel = staff ? Channel.BRANCH_CASH : Channel.SELF_SERVICE_SIMULATED;
        JournalEntry journal = ledger.post(JournalRequest.of(JournalType.DEPOSIT, References.next("DEP"),
                narrative(request.narrative(), staff ? "Cash deposit at branch" : "Simulated self-service deposit"),
                channel, currency, key, caller.actorId(), List.of(
                        PostingInstruction.debit(glAccounts.id(GlCode.CASH_VAULT), amount),
                        PostingInstruction.credit(account.getId(), amount))));
        log.info("Deposit posted journal={} account={} channel={}", journal.getId(),
                Masking.account(account.getAccountNumber()), channel);
        return toTransactionResponse(journal, account, null);
    }

    private TransactionResponse doWithdraw(AuthenticatedUser caller, String key, WithdrawalRequest request) {
        Account account = ownedOrStaff(caller, request.accountNumber());
        BigDecimal amount = Money.positive(request.amount(), "amount");
        String currency = currency(account, request.currency());
        boolean staff = caller.canManageAccounts();
        JournalEntry journal = ledger.post(JournalRequest.of(JournalType.WITHDRAWAL, References.next("WDL"),
                narrative(request.narrative(), staff ? "Cash withdrawal at branch" : "Simulated cash withdrawal"),
                staff ? Channel.BRANCH_CASH : Channel.SELF_SERVICE_SIMULATED, currency, key, caller.actorId(), List.of(
                        PostingInstruction.debit(account.getId(), amount, FundsCheck.STANDARD, LimitCategory.WITHDRAWAL),
                        PostingInstruction.credit(glAccounts.id(GlCode.CASH_VAULT), amount))));
        log.info("Withdrawal posted journal={} account={}", journal.getId(), Masking.account(account.getAccountNumber()));
        return toTransactionResponse(journal, account, null);
    }

    private TransactionResponse doTransfer(AuthenticatedUser caller, String key, TransferRequest request) {
        Account from = ownedOrStaff(caller, request.fromAccountNumber());
        Account to = accountService.requireByNumber(request.toAccountNumber());
        if (!to.isCustomerAccount()) {
            throw BankingException.notFound("ACCOUNT_NOT_FOUND", "Beneficiary account not found");
        }
        if (from.getId().equals(to.getId())) {
            throw BankingException.badRequest("SAME_ACCOUNT", "Source and destination accounts must differ");
        }
        BigDecimal amount = Money.positive(request.amount(), "amount");
        String currency = currency(from, request.currency());
        if (!to.getCurrency().equals(currency)) {
            throw BankingException.unprocessable("CURRENCY_MISMATCH", "Accounts have different currencies");
        }
        JournalEntry journal = ledger.post(JournalRequest.of(JournalType.INTERNAL_TRANSFER, References.next("TRF"),
                narrative(request.narrative(), "Internal transfer"), Channel.ONLINE, currency, key, caller.actorId(),
                List.of(
                        PostingInstruction.debit(from.getId(), amount, FundsCheck.STANDARD, LimitCategory.TRANSFER),
                        PostingInstruction.credit(to.getId(), amount))));
        log.info("Transfer posted journal={} from={} to={}", journal.getId(), Masking.account(from.getAccountNumber()),
                Masking.account(to.getAccountNumber()));
        return toTransactionResponse(journal, from, Masking.account(to.getAccountNumber()));
    }

    private ExternalTransferResponse doExternalTransfer(AuthenticatedUser caller, String key,
                                                        ExternalTransferRequest request) {
        Account from = ownedOrStaff(caller, request.fromAccountNumber());
        BigDecimal amount = Money.positive(request.amount(), "amount");
        String currency = currency(from, request.currency());
        String reference = References.next("EXT");
        JournalEntry journal = ledger.post(JournalRequest.of(JournalType.EXTERNAL_TRANSFER, reference,
                narrative(request.narrative(), "External transfer (simulated rail)"), Channel.EXTERNAL_RAIL_SIMULATED,
                currency, key, caller.actorId(), List.of(
                        PostingInstruction.debit(from.getId(), amount, FundsCheck.STANDARD, LimitCategory.TRANSFER),
                        PostingInstruction.credit(glAccounts.id(GlCode.EXTERNAL_CLEARING), amount))));
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        ExternalTransfer transfer = externalTransfers.save(new ExternalTransfer(from.getId(), journal.getId(),
                request.beneficiaryIfsc(), request.beneficiaryAccountNumber(), request.beneficiaryName().trim(), amount,
                currency, caller.userId(), now.plusSeconds(properties.external().settleDelaySeconds()), now));
        log.info("External transfer queued id={} journal={} from={} ifsc={} beneficiary={}", transfer.getId(),
                journal.getId(), Masking.account(from.getAccountNumber()), request.beneficiaryIfsc(),
                Masking.account(request.beneficiaryAccountNumber()));
        BigDecimal balanceAfter = postingFor(journal, from.getId()).getBalanceAfter();
        return toExternalResponse(transfer, from, balanceAfter);
    }

    private JournalResponse doReverse(AuthenticatedUser caller, String journalId, ReversalRequest request) {
        JournalEntry original = journals.findById(journalId)
                .orElseThrow(() -> BankingException.notFound("TRANSACTION_NOT_FOUND", "Transaction not found"));
        if (!JournalType.MANUALLY_REVERSIBLE.contains(original.getType())) {
            throw BankingException.conflict("REVERSAL_NOT_ALLOWED",
                    original.getType() + " transactions are reversed by their owning process, not manually");
        }
        JournalEntry reversal = ledger.reverse(journalId, request.reason(), caller.actorId(), Channel.BACK_OFFICE,
                FundsCheck.OVERDRAFT_ONLY);
        Map<Long, Account> involved = accounts.findAllById(reversal.getPostings().stream()
                        .map(LedgerPosting::getAccountId).distinct().toList())
                .stream().collect(Collectors.toMap(Account::getId, Function.identity()));
        return toJournalResponse(reversal, involved, caller);
    }

    /**
     * Wraps an operation with caller checks, idempotency and audit. Failure audit runs after the business
     * transaction rolled back, so it never competes for a second pooled connection.
     */
    private <T> IdempotentResult<T> moneyOperation(AuthenticatedUser caller, String key, String action, Object request,
                                                   Class<T> responseType, Supplier<T> work,
                                                   Function<T, String> resourceId) {
        try {
            customerStatus.assertCallerMayTransact(caller);
            return idempotency.execute(caller.actorId(), key, action, request, responseType, CREATED, () -> {
                T body = work.get();
                audit.success(caller.actorId(), action, RESOURCE, resourceId.apply(body), null);
                return body;
            });
        } catch (BankingException ex) {
            audit.failure(caller.actorId(), action, RESOURCE, null, "code=" + ex.code());
            throw ex;
        }
    }

    // ---------------------------------------------------------------- helpers

    private Account ownedOrStaff(AuthenticatedUser caller, String accountNumber) {
        Account account = accountService.requireByNumber(accountNumber);
        if (!account.isCustomerAccount()
                || (!caller.canManageAccounts() && !account.isOwnedBy(caller.userId()))) {
            throw BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found");
        }
        return account;
    }

    private static String currency(Account account, String requested) {
        if (requested != null && !requested.equals(account.getCurrency())) {
            throw BankingException.unprocessable("CURRENCY_MISMATCH", "Requested currency does not match the account");
        }
        return account.getCurrency();
    }

    private static String narrative(String provided, String fallback) {
        return provided == null || provided.isBlank() ? fallback : provided.trim();
    }

    private static LedgerPosting postingFor(JournalEntry journal, Long accountId) {
        return journal.getPostings().stream()
                .filter(p -> p.getAccountId().equals(accountId))
                .reduce((first, second) -> second)
                .orElseThrow(() -> new IllegalStateException("Journal has no posting for account"));
    }

    private static boolean isSimulated(Channel channel) {
        return channel == Channel.SELF_SERVICE_SIMULATED || channel == Channel.EXTERNAL_RAIL_SIMULATED;
    }

    private static TransactionResponse toTransactionResponse(JournalEntry journal, Account account,
                                                             String counterpartyMasked) {
        LedgerPosting posting = postingFor(journal, account.getId());
        return new TransactionResponse(journal.getId(), journal.getType(), journal.getStatus(), journal.getChannel(),
                isSimulated(journal.getChannel()), journal.getTotalAmount(), journal.getCurrency(),
                journal.getReference(), journal.getNarrative(), account.getId(),
                Masking.account(account.getAccountNumber()), posting.getDirection(), posting.getBalanceAfter(),
                account.getAvailableBalance(), counterpartyMasked, journal.getCreatedAt());
    }

    private static ExternalTransferResponse toExternalResponse(ExternalTransfer t, Account from, BigDecimal balanceAfter) {
        return new ExternalTransferResponse(t.getId(), t.getJournalId(), t.getStatus(), t.getAmount(), t.getCurrency(),
                from.getId(), Masking.account(from.getAccountNumber()), t.getBeneficiaryIfsc(),
                Masking.account(t.getBeneficiaryAccountNumber()), t.getBeneficiaryName(), balanceAfter,
                t.getFailureReason(), t.getRailReference(), t.getSettlementJournalId(), t.getReversalJournalId(),
                t.getCreatedAt(), t.getUpdatedAt());
    }

    static JournalResponse toJournalResponse(JournalEntry journal, Map<Long, Account> involved, AuthenticatedUser caller) {
        boolean staff = caller.canManageAccounts();
        List<PostingView> postings = journal.getPostings().stream()
                .filter(p -> staff || (involved.get(p.getAccountId()) != null
                        && involved.get(p.getAccountId()).isCustomerAccount()))
                .map(p -> {
                    Account account = involved.get(p.getAccountId());
                    boolean visibleBalance = staff || (account != null && account.isOwnedBy(caller.userId()));
                    return new PostingView(p.getAccountId(),
                            account == null ? null : Masking.account(account.getAccountNumber()),
                            p.getDirection(), p.getAmount(), visibleBalance ? p.getBalanceAfter() : null);
                })
                .toList();
        return new JournalResponse(journal.getId(), journal.getType(), journal.getStatus(), journal.getChannel(),
                journal.getReference(), journal.getNarrative(), journal.getCurrency(), journal.getTotalAmount(),
                journal.getReversalOf(), journal.getReversedBy(), staff ? journal.getCreatedBy() : null,
                journal.getCreatedAt(), postings);
    }
}
