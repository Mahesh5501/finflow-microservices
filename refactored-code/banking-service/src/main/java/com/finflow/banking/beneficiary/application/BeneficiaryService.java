package com.finflow.banking.beneficiary.application;

import com.finflow.banking.account.application.AccountService;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.persistence.AccountLocker;
import com.finflow.banking.audit.AuditService;
import com.finflow.banking.beneficiary.api.BeneficiaryDtos.AddBeneficiaryRequest;
import com.finflow.banking.beneficiary.api.BeneficiaryDtos.BeneficiaryResponse;
import com.finflow.banking.beneficiary.api.BeneficiaryDtos.PayBeneficiaryRequest;
import com.finflow.banking.beneficiary.domain.Beneficiary;
import com.finflow.banking.beneficiary.persistence.BeneficiaryRepository;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.idempotency.IdempotentResult;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ExternalTransferRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ExternalTransferResponse;
import com.finflow.banking.transaction.application.TransactionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Saved payees for one customer account. Paying a payee builds the existing external-transfer
 * request so limits, idempotency and the simulated rail stay in {@link TransactionService}.
 */
@Service
public class BeneficiaryService {

    static final int MAX_PAYEES = 20;

    private static final Pattern NICKNAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9 ._-]{0,39}$");
    private static final Pattern IFSC = Pattern.compile("^[A-Z]{4}0[A-Z0-9]{6}$");
    private static final Pattern ACCOUNT_NUMBER = Pattern.compile("^[0-9]{9,18}$");

    private final AccountService accountService;
    private final AccountLocker accountLocker;
    private final BeneficiaryRepository beneficiaries;
    private final TransactionService transactionService;
    private final AuditService audit;
    private final Clock clock;

    public BeneficiaryService(AccountService accountService, AccountLocker accountLocker,
                              BeneficiaryRepository beneficiaries, TransactionService transactionService,
                              AuditService audit, Clock clock) {
        this.accountService = accountService;
        this.accountLocker = accountLocker;
        this.beneficiaries = beneficiaries;
        this.transactionService = transactionService;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public BeneficiaryResponse add(AuthenticatedUser caller, Long accountId, AddBeneficiaryRequest request) {
        Account account = requireCustomerAccount(caller, accountId);
        accountLocker.lock(account.getId());
        String nickname = request.nickname().trim();
        String name = request.beneficiaryName().trim();
        String ifsc = request.ifsc().trim().toUpperCase();
        String number = request.accountNumber().trim();
        validate(nickname, name, ifsc, number);
        if (number.equals(account.getAccountNumber())) {
            throw BankingException.badRequest("SAME_ACCOUNT", "A payee cannot be this account");
        }
        if (beneficiaries.countByAccountId(account.getId()) >= MAX_PAYEES) {
            throw BankingException.unprocessable("BENEFICIARY_LIMIT",
                    "An account can have at most " + MAX_PAYEES + " saved payees");
        }
        if (beneficiaries.existsByAccountIdAndNicknameIgnoreCase(account.getId(), nickname)
                || beneficiaries.existsByAccountIdAndIfscAndAccountNumber(account.getId(), ifsc, number)) {
            throw BankingException.conflict("BENEFICIARY_EXISTS",
                    "A payee with that nickname or account already exists");
        }
        Beneficiary saved;
        try {
            saved = beneficiaries.saveAndFlush(new Beneficiary(
                    account.getId(), nickname, name, number, ifsc, clock.instant()));
        } catch (DataIntegrityViolationException ex) {
            throw BankingException.conflict("BENEFICIARY_EXISTS",
                    "A payee with that nickname or account already exists");
        }
        audit.success(caller.actorId(), "BENEFICIARY_ADDED", "ACCOUNT", String.valueOf(account.getId()),
                "beneficiaryId=" + saved.getId());
        return BeneficiaryResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<BeneficiaryResponse> list(AuthenticatedUser caller, Long accountId) {
        Account account = accountService.requireAccessible(caller, accountId);
        if (!account.isCustomerAccount()) {
            throw BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found");
        }
        return beneficiaries.findByAccountIdOrderByCreatedAtAscIdAsc(account.getId()).stream()
                .map(BeneficiaryResponse::from)
                .toList();
    }

    @Transactional
    public void remove(AuthenticatedUser caller, Long accountId, Long beneficiaryId) {
        Account account = accountService.requireAccessible(caller, accountId);
        if (!account.isCustomerAccount()) {
            throw BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found");
        }
        Beneficiary beneficiary = beneficiaries.findByIdAndAccountId(beneficiaryId, account.getId())
                .orElseThrow(() -> BankingException.notFound("BENEFICIARY_NOT_FOUND", "Payee not found"));
        beneficiaries.delete(beneficiary);
        audit.success(caller.actorId(), "BENEFICIARY_REMOVED", "ACCOUNT", String.valueOf(account.getId()),
                "beneficiaryId=" + beneficiaryId);
    }

    /**
     * Not transactional. {@link TransactionService#externalTransfer} owns the money transaction and idempotency.
     */
    public IdempotentResult<ExternalTransferResponse> pay(AuthenticatedUser caller, Long accountId,
                                                          Long beneficiaryId, String idempotencyKey,
                                                          PayBeneficiaryRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw BankingException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key is required");
        }
        Account account = requireCustomerAccount(caller, accountId);
        Beneficiary beneficiary = beneficiaries.findByIdAndAccountId(beneficiaryId, account.getId())
                .orElseThrow(() -> BankingException.notFound("BENEFICIARY_NOT_FOUND", "Payee not found"));
        String narrative = request.narrative() == null || request.narrative().isBlank()
                ? "Pay " + beneficiary.getNickname()
                : request.narrative().trim();
        ExternalTransferRequest transfer = new ExternalTransferRequest(
                account.getAccountNumber(),
                beneficiary.getIfsc(),
                beneficiary.getAccountNumber(),
                beneficiary.getBeneficiaryName(),
                request.amount(),
                request.currency(),
                narrative);
        return transactionService.externalTransfer(caller, idempotencyKey.trim(), transfer);
    }

    private Account requireCustomerAccount(AuthenticatedUser caller, Long accountId) {
        Account account = accountService.requireAccessible(caller, accountId);
        if (!account.isCustomerAccount()) {
            throw BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found");
        }
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw BankingException.conflict("ACCOUNT_NOT_ACTIVE", "Payees require an active account");
        }
        return account;
    }

    private static void validate(String nickname, String name, String ifsc, String number) {
        if (!NICKNAME.matcher(nickname).matches()) {
            throw BankingException.badRequest("INVALID_NICKNAME", "nickname must start with a letter or digit");
        }
        if (name.isEmpty() || name.length() > 100) {
            throw BankingException.badRequest("INVALID_BENEFICIARY_NAME", "beneficiaryName is required");
        }
        if (!IFSC.matcher(ifsc).matches()) {
            throw BankingException.badRequest("INVALID_IFSC", "ifsc must be a valid IFSC");
        }
        if (!ACCOUNT_NUMBER.matcher(number).matches()) {
            throw BankingException.badRequest("INVALID_ACCOUNT_NUMBER", "accountNumber must be 9-18 digits");
        }
    }
}
