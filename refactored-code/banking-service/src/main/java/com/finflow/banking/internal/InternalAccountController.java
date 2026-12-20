package com.finflow.banking.internal;

import com.finflow.banking.account.application.AccountNumberGenerator;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.account.persistence.AccountRepository;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.common.Masking;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/** Service-to-service API (X-Internal-Token). Never routed by the gateway. */
@RestController
@RequestMapping("/internal/v1/accounts")
@Tag(name = "Internal", description = "Service-to-service endpoints guarded by X-Internal-Token")
@SecurityRequirement(name = "internalToken")
public class InternalAccountController {

    private final AccountRepository accounts;

    public InternalAccountController(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public record AccountOwnerResponse(
            Long accountId,
            String accountNumberMasked,
            Long customerUserId,
            AccountType type,
            AccountStatus status,
            String currency,
            boolean active
    ) {
    }

    /** Either {@code accountNumber} (12 digits) or {@code accountId} (numeric id) identifies the account. */
    public record VerifyOwnershipRequest(
            @Size(max = 20) String accountNumber,
            @Size(max = 20) String accountId,
            @NotNull Long customerUserId
    ) {
    }

    public record VerifyOwnershipResponse(boolean owned, boolean active, Long accountId, String accountNumberMasked,
                                          String currency) {
    }

    @GetMapping("/{accountNumber}/owner")
    @Transactional(readOnly = true)
    @Operation(summary = "Resolve the owner of an account number")
    public AccountOwnerResponse owner(@PathVariable @NotBlank String accountNumber) {
        if (!AccountNumberGenerator.isValid(accountNumber)) {
            throw BankingException.badRequest("INVALID_ACCOUNT_NUMBER", "Account number is invalid");
        }
        Account account = accounts.findByAccountNumber(accountNumber)
                .filter(Account::isCustomerAccount)
                .orElseThrow(() -> BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found"));
        return new AccountOwnerResponse(account.getId(), Masking.account(account.getAccountNumber()),
                account.getCustomerUserId(), account.getType(), account.getStatus(), account.getCurrency(),
                account.getStatus() == AccountStatus.ACTIVE);
    }

    @PostMapping("/verify-ownership")
    @Transactional(readOnly = true)
    @Operation(summary = "Check that an account belongs to a customer and is active")
    public VerifyOwnershipResponse verifyOwnership(@Valid @RequestBody VerifyOwnershipRequest request) {
        Optional<Account> account = resolve(request.accountNumber(), request.accountId());
        if (account.isEmpty() || !account.get().isCustomerAccount()) {
            return new VerifyOwnershipResponse(false, false, null, null, null);
        }
        Account a = account.get();
        boolean owned = a.isOwnedBy(request.customerUserId());
        return new VerifyOwnershipResponse(owned, owned && a.getStatus() == AccountStatus.ACTIVE,
                owned ? a.getId() : null, owned ? Masking.account(a.getAccountNumber()) : null,
                owned ? a.getCurrency() : null);
    }

    private Optional<Account> resolve(String accountNumber, String accountId) {
        if (accountNumber != null && !accountNumber.isBlank()) {
            return AccountNumberGenerator.isValid(accountNumber.trim())
                    ? accounts.findByAccountNumber(accountNumber.trim())
                    : Optional.empty();
        }
        if (accountId != null && accountId.matches("^[0-9]{1,18}$")) {
            return accounts.findById(Long.valueOf(accountId));
        }
        throw BankingException.badRequest("ACCOUNT_REFERENCE_REQUIRED", "accountNumber or accountId is required");
    }
}
