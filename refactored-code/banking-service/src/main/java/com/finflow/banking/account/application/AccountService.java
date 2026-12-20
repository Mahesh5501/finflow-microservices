package com.finflow.banking.account.application;

import com.finflow.banking.account.api.dto.AccountDtos.AccountLimitsUsage;
import com.finflow.banking.account.api.dto.AccountDtos.AccountResponse;
import com.finflow.banking.account.api.dto.AccountDtos.OpenAccountRequest;
import com.finflow.banking.account.api.dto.AccountDtos.UpdateLimitsRequest;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.account.domain.HoldStatus;
import com.finflow.banking.account.persistence.AccountLocker;
import com.finflow.banking.account.persistence.AccountRepository;
import com.finflow.banking.account.persistence.HoldRepository;
import com.finflow.banking.audit.AuditService;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.common.CursorCodec;
import com.finflow.banking.common.CursorPage;
import com.finflow.banking.common.Masking;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.customer.CustomerStatusService;
import com.finflow.banking.ledger.application.DailyLimitService;
import com.finflow.banking.ledger.application.LedgerService;
import com.finflow.banking.ledger.application.LimitCategory;
import com.finflow.banking.messaging.EventTypes;
import com.finflow.banking.messaging.outbox.OutboxService;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.transaction.domain.ExternalTransferStatus;
import com.finflow.banking.transaction.persistence.ExternalTransferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);
    private static final String RESOURCE = "ACCOUNT";

    private final AccountRepository accounts;
    private final AccountLocker accountLocker;
    private final HoldRepository holds;
    private final ExternalTransferRepository externalTransfers;
    private final AccountNumberGenerator numberGenerator;
    private final CustomerStatusService customerStatus;
    private final DailyLimitService dailyLimits;
    private final OutboxService outbox;
    private final AuditService audit;
    private final BankingProperties properties;
    private final Clock clock;

    public AccountService(AccountRepository accounts, AccountLocker accountLocker, HoldRepository holds,
                          ExternalTransferRepository externalTransfers, AccountNumberGenerator numberGenerator,
                          CustomerStatusService customerStatus, DailyLimitService dailyLimits, OutboxService outbox,
                          AuditService audit, BankingProperties properties, Clock clock) {
        this.accounts = accounts;
        this.accountLocker = accountLocker;
        this.holds = holds;
        this.externalTransfers = externalTransfers;
        this.numberGenerator = numberGenerator;
        this.customerStatus = customerStatus;
        this.dailyLimits = dailyLimits;
        this.outbox = outbox;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public AccountResponse open(AuthenticatedUser caller, OpenAccountRequest request) {
        Long owner = request.customerUserId() == null ? caller.userId() : request.customerUserId();
        if (!owner.equals(caller.userId()) && !caller.canManageAccounts()) {
            throw BankingException.forbidden("FORBIDDEN", "Only bank staff can open accounts for another customer");
        }
        if (request.type() == AccountType.GL) {
            throw BankingException.badRequest("INVALID_ACCOUNT_TYPE", "Only SAVINGS or CURRENT accounts can be opened");
        }
        customerStatus.assertMayOpenAccount(caller, owner);

        String currency = request.currency() == null ? properties.defaultCurrency() : request.currency();
        BankingProperties.Product product = request.type() == AccountType.SAVINGS ? properties.savings() : properties.current();
        String number = numberGenerator.generateUnique(request.type(), accounts::existsByAccountNumber);
        Account account = accounts.saveAndFlush(Account.openCustomerAccount(number, owner, request.type(), currency,
                product.minimumBalance(), product.overdraftLimit(), product.dailyWithdrawalLimit(),
                product.dailyTransferLimit(), clock.instant()));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("accountId", account.getId());
        payload.put("accountNumberMasked", Masking.account(account.getAccountNumber()));
        payload.put("type", account.getType().name());
        payload.put("currency", account.getCurrency());
        outbox.enqueue(EventTypes.ACCOUNT_OPENED, LedgerService.ACCOUNT_AGGREGATE, String.valueOf(account.getId()),
                owner, payload);
        audit.success(caller.actorId(), "ACCOUNT_OPEN", RESOURCE, String.valueOf(account.getId()),
                "type=" + account.getType());
        log.info("Account opened id={} number={} type={}", account.getId(), Masking.account(number), account.getType());
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public AccountResponse get(AuthenticatedUser caller, Long accountId) {
        return AccountResponse.from(requireAccessible(caller, accountId));
    }

    @Transactional(readOnly = true)
    public CursorPage<AccountResponse> list(AuthenticatedUser caller, Long customerUserId, AccountType type,
                                            Integer limit, String cursor) {
        int size = CursorCodec.limit(limit);
        CursorCodec.Position position = CursorCodec.decode(cursor);
        PageRequest page = PageRequest.of(0, size + 1);
        List<Account> rows;
        if (customerUserId != null && !customerUserId.equals(caller.userId())) {
            requireManage(caller);
            rows = accounts.pageByCustomer(customerUserId, position.createdAt(), position.id(), page);
        } else if (customerUserId == null && caller.canManageAccounts() && type != null) {
            rows = accounts.pageByTypes(List.of(type), position.createdAt(), position.id(), page);
        } else {
            rows = accounts.pageByCustomer(caller.userId(), position.createdAt(), position.id(), page);
        }
        return CursorCodec.page(rows, size, Account::getCreatedAt, Account::getId, AccountResponse::from);
    }

    @Transactional
    public AccountResponse close(AuthenticatedUser caller, Long accountId) {
        Account account = requireAccessible(caller, accountId);
        account = accountLocker.lock(account.getId());
        if (account.isGl()) {
            throw BankingException.badRequest("INVALID_ACCOUNT_TYPE", "GL accounts cannot be closed");
        }
        if (account.getStatus() == AccountStatus.CLOSED) {
            throw BankingException.conflict("ACCOUNT_CLOSED", "Account is already closed");
        }
        if (account.getLedgerBalance().signum() != 0 || account.getAvailableBalance().signum() != 0) {
            throw BankingException.unprocessable("NON_ZERO_BALANCE", "Account balance must be zero before closing");
        }
        if (holds.existsByAccountIdAndStatus(account.getId(), HoldStatus.ACTIVE)) {
            throw BankingException.unprocessable("ACTIVE_HOLDS", "Account has active holds");
        }
        if (externalTransfers.existsByAccountIdAndStatus(account.getId(), ExternalTransferStatus.PENDING)) {
            throw BankingException.unprocessable("PENDING_TRANSFERS", "Account has pending external transfers");
        }
        account.changeStatus(AccountStatus.CLOSED, "Closed by " + (account.isOwnedBy(caller.userId()) ? "customer" : "bank"),
                clock.instant());
        statusChanged(caller, account, "ACCOUNT_CLOSE");
        return AccountResponse.from(account);
    }

    @Transactional
    public AccountResponse changeStatus(AuthenticatedUser caller, Long accountId, AccountStatus target, String reason) {
        requireManage(caller);
        Account account = accountLocker.lock(accountId);
        if (account.isGl()) {
            throw BankingException.badRequest("INVALID_ACCOUNT_TYPE", "GL account status cannot be changed");
        }
        AccountStatus current = account.getStatus();
        boolean allowed = switch (target) {
            case SUSPENDED, FROZEN -> current == AccountStatus.ACTIVE
                    || (current != target && (current == AccountStatus.SUSPENDED || current == AccountStatus.FROZEN));
            case ACTIVE -> current == AccountStatus.SUSPENDED || current == AccountStatus.FROZEN
                    || current == AccountStatus.PENDING;
            default -> false;
        };
        if (!allowed) {
            throw BankingException.conflict("INVALID_STATUS_TRANSITION",
                    "Cannot change account status from " + current + " to " + target);
        }
        account.changeStatus(target, reason, clock.instant());
        String action = switch (target) {
            case SUSPENDED -> "ACCOUNT_SUSPEND";
            case FROZEN -> "ACCOUNT_FREEZE";
            default -> "ACCOUNT_REACTIVATE";
        };
        statusChanged(caller, account, action);
        return AccountResponse.from(account);
    }

    @Transactional
    public AccountResponse updateLimits(AuthenticatedUser caller, Long accountId, UpdateLimitsRequest request) {
        requireManage(caller);
        Account account = accountLocker.lock(accountId);
        if (!account.isCustomerAccount() || account.getStatus() == AccountStatus.CLOSED) {
            throw BankingException.unprocessable("INVALID_ACCOUNT", "Limits can only be changed on open customer accounts");
        }
        try {
            account.updateLimits(request.minimumBalance(), request.overdraftLimit(), request.dailyWithdrawalLimit(),
                    request.dailyTransferLimit(), clock.instant());
        } catch (IllegalArgumentException ex) {
            throw BankingException.badRequest("INVALID_LIMITS", ex.getMessage());
        }
        audit.success(caller.actorId(), "ACCOUNT_LIMITS_UPDATE", RESOURCE, String.valueOf(account.getId()), null);
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public AccountLimitsUsage limitsUsage(AuthenticatedUser caller, Long accountId) {
        Account account = requireAccessible(caller, accountId);
        return new AccountLimitsUsage(account.getId(), dailyLimits.currentBusinessDay().date().toString(),
                account.getDailyWithdrawalLimit(), dailyLimits.usedToday(account.getId(), LimitCategory.WITHDRAWAL),
                account.getDailyTransferLimit(), dailyLimits.usedToday(account.getId(), LimitCategory.TRANSFER));
    }

    /** Owner or {@code accounts:manage}; GL accounts are visible to staff only. Missing and foreign look the same (404). */
    @Transactional(readOnly = true)
    public Account requireAccessible(AuthenticatedUser caller, Long accountId) {
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found"));
        if (caller.canManageAccounts() || account.isOwnedBy(caller.userId())) {
            return account;
        }
        throw BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found");
    }

    @Transactional(readOnly = true)
    public Account requireByNumber(String accountNumber) {
        String normalized = accountNumber == null ? "" : accountNumber.trim();
        if (!AccountNumberGenerator.isValid(normalized)) {
            throw BankingException.badRequest("INVALID_ACCOUNT_NUMBER", "Account number is invalid");
        }
        return accounts.findByAccountNumber(normalized)
                .orElseThrow(() -> BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found"));
    }

    private void statusChanged(AuthenticatedUser caller, Account account, String action) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("accountId", account.getId());
        payload.put("status", account.getStatus().name());
        outbox.enqueue(EventTypes.ACCOUNT_STATUS_CHANGED, LedgerService.ACCOUNT_AGGREGATE,
                String.valueOf(account.getId()), account.getCustomerUserId(), payload);
        audit.success(caller.actorId(), action, RESOURCE, String.valueOf(account.getId()),
                "status=" + account.getStatus().name().toLowerCase(Locale.ROOT));
    }

    private static void requireManage(AuthenticatedUser caller) {
        if (!caller.canManageAccounts()) {
            throw BankingException.forbidden("FORBIDDEN", "accounts:manage permission required");
        }
    }
}
