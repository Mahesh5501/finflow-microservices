package com.finflow.banking.account.application;

import com.finflow.banking.account.api.dto.AccountDtos.HoldResponse;
import com.finflow.banking.account.api.dto.AccountDtos.PlaceHoldRequest;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.domain.Hold;
import com.finflow.banking.account.domain.HoldStatus;
import com.finflow.banking.account.persistence.AccountLocker;
import com.finflow.banking.account.persistence.HoldRepository;
import com.finflow.banking.audit.AuditService;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.common.Money;
import com.finflow.banking.security.AuthenticatedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** Holds (liens) placed/released by bank staff. Available balance = ledger balance − active holds. */
@Service
public class HoldService {

    private static final Logger log = LoggerFactory.getLogger(HoldService.class);
    private static final String RESOURCE = "HOLD";

    private final HoldRepository holds;
    private final AccountLocker accountLocker;
    private final AccountService accountService;
    private final AuditService audit;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public HoldService(HoldRepository holds, AccountLocker accountLocker, AccountService accountService,
                       AuditService audit, TransactionTemplate transactionTemplate, Clock clock) {
        this.holds = holds;
        this.accountLocker = accountLocker;
        this.accountService = accountService;
        this.audit = audit;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    @Transactional
    public HoldResponse place(AuthenticatedUser caller, Long accountId, PlaceHoldRequest request) {
        requireManage(caller);
        BigDecimal amount = Money.positive(request.amount(), "amount");
        Account account = accountLocker.lock(accountId);
        if (!account.isCustomerAccount() || account.getStatus() == AccountStatus.CLOSED) {
            throw BankingException.unprocessable("INVALID_ACCOUNT", "Holds can only be placed on open customer accounts");
        }
        if (account.getAvailableBalance().compareTo(amount) < 0) {
            throw BankingException.unprocessable("INSUFFICIENT_FUNDS", "Hold amount exceeds available balance");
        }
        Instant now = clock.instant();
        Hold hold = holds.save(new Hold(account.getId(), amount, request.reason(), caller.actorId(),
                request.expiresAt(), now));
        account.placeHold(amount, now);
        audit.success(caller.actorId(), "HOLD_PLACE", RESOURCE, String.valueOf(hold.getId()),
                "accountId=" + account.getId() + " amount=" + amount.toPlainString());
        return HoldResponse.from(hold);
    }

    @Transactional
    public HoldResponse release(AuthenticatedUser caller, Long accountId, Long holdId) {
        requireManage(caller);
        Account account = accountLocker.lock(accountId);
        Hold hold = holds.lockById(holdId)
                .filter(h -> h.getAccountId().equals(account.getId()))
                .orElseThrow(() -> BankingException.notFound("HOLD_NOT_FOUND", "Hold not found"));
        if (hold.getStatus() != HoldStatus.ACTIVE) {
            throw BankingException.conflict("HOLD_NOT_ACTIVE", "Hold is not active");
        }
        Instant now = clock.instant();
        hold.release(HoldStatus.RELEASED, caller.actorId(), now);
        account.releaseHold(hold.getAmount(), now);
        audit.success(caller.actorId(), "HOLD_RELEASE", RESOURCE, String.valueOf(hold.getId()),
                "accountId=" + account.getId());
        return HoldResponse.from(hold);
    }

    @Transactional(readOnly = true)
    public List<HoldResponse> list(AuthenticatedUser caller, Long accountId) {
        Account account = accountService.requireAccessible(caller, accountId);
        return holds.findByAccountIdOrderByCreatedAtDescIdDesc(account.getId()).stream().map(HoldResponse::from).toList();
    }

    /** Releases expired holds, one transaction per hold (account lock first, then hold lock - same order as release). */
    @Scheduled(fixedDelayString = "${finflow.banking.holds.expiry-poll-ms:60000}",
            initialDelayString = "${finflow.banking.holds.expiry-poll-ms:60000}")
    public void expireHolds() {
        List<Long> due = holds.findExpiredIds(HoldStatus.ACTIVE, clock.instant(), PageRequest.of(0, 100));
        for (Long holdId : due) {
            try {
                transactionTemplate.executeWithoutResult(status -> holds.findById(holdId).ifPresent(snapshot -> {
                    Account account = accountLocker.lock(snapshot.getAccountId());
                    Hold hold = holds.lockById(holdId).orElseThrow();
                    if (hold.getStatus() == HoldStatus.ACTIVE) {
                        Instant now = clock.instant();
                        hold.release(HoldStatus.EXPIRED, "system", now);
                        account.releaseHold(hold.getAmount(), now);
                        audit.success("system", "HOLD_EXPIRE", RESOURCE, String.valueOf(holdId),
                                "accountId=" + account.getId());
                    }
                }));
            } catch (Exception ex) {
                log.warn("Hold expiry failed holdId={} error={}", holdId, ex.getClass().getSimpleName());
            }
        }
    }

    private static void requireManage(AuthenticatedUser caller) {
        if (!caller.canManageAccounts()) {
            throw BankingException.forbidden("FORBIDDEN", "accounts:manage permission required");
        }
    }
}
