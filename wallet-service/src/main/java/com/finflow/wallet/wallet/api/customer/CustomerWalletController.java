package com.finflow.wallet.wallet.api.customer;

import com.finflow.wallet.idempotency.IdempotencyService;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.security.CurrentUser;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.dto.TopUpRequest;
import com.finflow.wallet.wallet.dto.TransactionResponse;
import com.finflow.wallet.wallet.dto.WalletRequest;
import com.finflow.wallet.wallet.dto.WalletResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Legacy shopper wallet API (default-currency wallet, no wallet id needed). Kept for existing clients;
 * new clients use {@code /api/v1/wallets/**}.
 */
@RestController
@RequestMapping("/api/v1/customer/wallet")
@Validated
@Tag(name = "Customer wallet (legacy)")
public class CustomerWalletController {

    private final WalletService walletService;
    private final IdempotencyService idempotency;

    public CustomerWalletController(WalletService walletService, IdempotencyService idempotency) {
        this.walletService = walletService;
        this.idempotency = idempotency;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "My default-currency wallet")
    public WalletResponse getWallet(Authentication authentication) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        return walletService.getWalletByUser(caller.userId(), null, caller);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Open (get-or-create) my wallet in a currency")
    public ResponseEntity<WalletResponse> openWallet(Authentication authentication, @Valid @RequestBody WalletRequest request) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        boolean existed = walletService.hasWallet(caller.userId(), request.currency());
        WalletResponse wallet = walletService.ensureWallet(caller, request.currency());
        return existed ? ResponseEntity.ok(wallet) : ResponseEntity.status(HttpStatus.CREATED).body(wallet);
    }

    @PostMapping("/top-ups")
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Top up my default wallet via the SIMULATED card/UPI provider")
    public ResponseEntity<?> topUp(
            Authentication authentication,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody TopUpRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        return idempotency.execute(caller.actor(), idempotencyKey, "POST /customer/wallet/top-ups", request, () -> {
            WalletResponse wallet = walletService.ensureWallet(caller, walletService.defaultCurrency());
            return ResponseEntity.ok(walletService.topUp(wallet.walletId(), caller, request));
        });
    }

    @GetMapping("/transactions")
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "Latest 100 transactions of my default wallet")
    public List<TransactionResponse> transactions(Authentication authentication) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        WalletResponse wallet = walletService.getWalletByUser(caller.userId(), null, caller);
        return walletService.legacyTransactions(wallet.walletId(), caller);
    }
}
