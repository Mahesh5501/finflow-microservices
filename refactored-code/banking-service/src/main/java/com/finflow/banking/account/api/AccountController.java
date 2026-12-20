package com.finflow.banking.account.api;

import com.finflow.banking.account.api.dto.AccountDtos.AccountLimitsUsage;
import com.finflow.banking.account.api.dto.AccountDtos.AccountResponse;
import com.finflow.banking.account.api.dto.AccountDtos.HoldResponse;
import com.finflow.banking.account.api.dto.AccountDtos.OpenAccountRequest;
import com.finflow.banking.account.api.dto.AccountDtos.PlaceHoldRequest;
import com.finflow.banking.account.api.dto.AccountDtos.StatusChangeRequest;
import com.finflow.banking.account.api.dto.AccountDtos.UpdateLimitsRequest;
import com.finflow.banking.account.application.AccountService;
import com.finflow.banking.account.application.HoldService;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.common.CursorPage;
import com.finflow.banking.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/accounts")
@Tag(name = "Accounts", description = "Savings/current accounts, status, limits and holds")
public class AccountController {

    private final AccountService accountService;
    private final HoldService holdService;

    public AccountController(AccountService accountService, HoldService holdService) {
        this.accountService = accountService;
        this.holdService = holdService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('accounts:write')")
    @Operation(summary = "Open a SAVINGS or CURRENT account (own, or for a customer with accounts:manage)")
    public ResponseEntity<AccountResponse> open(@AuthenticationPrincipal AuthenticatedUser user,
                                                @Valid @RequestBody OpenAccountRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(accountService.open(user, request));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('accounts:read')")
    @Operation(summary = "List accounts (own; staff may filter by customerUserId or type)")
    public CursorPage<AccountResponse> list(@AuthenticationPrincipal AuthenticatedUser user,
                                            @RequestParam(required = false) Long customerUserId,
                                            @RequestParam(required = false) AccountType type,
                                            @RequestParam(required = false) Integer limit,
                                            @RequestParam(required = false) String cursor) {
        return accountService.list(user, customerUserId, type, limit, cursor);
    }

    @GetMapping("/{accountId}")
    @PreAuthorize("hasAuthority('accounts:read')")
    public AccountResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId) {
        return accountService.get(user, accountId);
    }

    @GetMapping("/{accountId}/limits")
    @PreAuthorize("hasAuthority('accounts:read')")
    @Operation(summary = "Daily limits and usage for the current Asia/Kolkata business day")
    public AccountLimitsUsage limits(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId) {
        return accountService.limitsUsage(user, accountId);
    }

    @PatchMapping("/{accountId}/limits")
    @PreAuthorize("hasAuthority('accounts:manage')")
    public AccountResponse updateLimits(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId,
                                        @Valid @RequestBody UpdateLimitsRequest request) {
        return accountService.updateLimits(user, accountId, request);
    }

    @PostMapping("/{accountId}/close")
    @PreAuthorize("hasAuthority('accounts:write') or hasAuthority('accounts:manage')")
    @Operation(summary = "Close an account (zero balance, no holds, no pending external transfers)")
    public AccountResponse close(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId) {
        return accountService.close(user, accountId);
    }

    @PostMapping("/{accountId}/suspend")
    @PreAuthorize("hasAuthority('accounts:manage')")
    public AccountResponse suspend(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId,
                                   @Valid @RequestBody StatusChangeRequest request) {
        return accountService.changeStatus(user, accountId, AccountStatus.SUSPENDED, request.reason());
    }

    @PostMapping("/{accountId}/freeze")
    @PreAuthorize("hasAuthority('accounts:manage')")
    public AccountResponse freeze(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId,
                                  @Valid @RequestBody StatusChangeRequest request) {
        return accountService.changeStatus(user, accountId, AccountStatus.FROZEN, request.reason());
    }

    @PostMapping("/{accountId}/reactivate")
    @PreAuthorize("hasAuthority('accounts:manage')")
    public AccountResponse reactivate(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId,
                                      @Valid @RequestBody StatusChangeRequest request) {
        return accountService.changeStatus(user, accountId, AccountStatus.ACTIVE, request.reason());
    }

    @PostMapping("/{accountId}/holds")
    @PreAuthorize("hasAuthority('accounts:manage')")
    public ResponseEntity<HoldResponse> placeHold(@AuthenticationPrincipal AuthenticatedUser user,
                                                  @PathVariable Long accountId,
                                                  @Valid @RequestBody PlaceHoldRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(holdService.place(user, accountId, request));
    }

    @GetMapping("/{accountId}/holds")
    @PreAuthorize("hasAuthority('accounts:read')")
    public List<HoldResponse> holds(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId) {
        return holdService.list(user, accountId);
    }

    @PostMapping("/{accountId}/holds/{holdId}/release")
    @PreAuthorize("hasAuthority('accounts:manage')")
    public HoldResponse releaseHold(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long accountId,
                                    @PathVariable Long holdId) {
        return holdService.release(user, accountId, holdId);
    }
}
