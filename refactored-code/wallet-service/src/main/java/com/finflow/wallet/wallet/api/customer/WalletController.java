package com.finflow.wallet.wallet.api.customer;

import com.finflow.wallet.common.CursorPage;
import com.finflow.wallet.idempotency.IdempotencyService;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.security.CurrentUser;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.dto.FreezeRequest;
import com.finflow.wallet.wallet.dto.HistoryItem;
import com.finflow.wallet.wallet.dto.LimitsResponse;
import com.finflow.wallet.wallet.dto.TopUpRequest;
import com.finflow.wallet.wallet.dto.TransferRequest;
import com.finflow.wallet.wallet.dto.WalletRequest;
import com.finflow.wallet.wallet.dto.WalletResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Wallet API: create/list, cursor history, top-up, P2P, limits, freeze/unfreeze.
 * {@code GET /api/v1/wallets/{walletId}} lives in {@code IntegrationWalletController} (shared commerce contract).
 */
@RestController
@RequestMapping("/api/v1/wallets")
@Validated
@Tag(name = "Wallets")
public class WalletController {

    private final WalletService walletService;
    private final IdempotencyService idempotency;

    public WalletController(WalletService walletService, IdempotencyService idempotency) {
        this.walletService = walletService;
        this.idempotency = idempotency;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Create a wallet (one per customer per currency)")
    public ResponseEntity<WalletResponse> create(Authentication authentication, @Valid @RequestBody WalletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(walletService.createWallet(CurrentUser.of(authentication), request.currency()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "List my wallets (wallet:manage may pass userId)")
    public List<WalletResponse> list(Authentication authentication, @RequestParam(required = false) @Positive Long userId) {
        return walletService.listWallets(CurrentUser.of(authentication), userId);
    }

    @GetMapping("/{walletId}/history")
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "Wallet history (postings), cursor paginated, newest first")
    public CursorPage<HistoryItem> history(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor
    ) {
        return walletService.history(walletId, CurrentUser.of(authentication), limit, cursor);
    }

    @GetMapping("/{walletId}/limits")
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "Effective KYC-tiered limits and today's usage")
    public LimitsResponse limits(Authentication authentication, @PathVariable @Positive Long walletId) {
        return walletService.limits(walletId, CurrentUser.of(authentication));
    }

    @PostMapping("/{walletId}/top-ups")
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Top up via SIMULATED card/UPI provider (Idempotency-Key required)")
    public ResponseEntity<?> topUp(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody TopUpRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        return idempotency.execute(caller.actor(), idempotencyKey, "POST /wallets/" + walletId + "/top-ups", request,
                () -> ResponseEntity.status(HttpStatus.CREATED).body(walletService.topUp(walletId, caller, request)));
    }

    @PostMapping("/{walletId}/transfers")
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Wallet-to-wallet transfer by recipient wallet id or user id (Idempotency-Key required)")
    public ResponseEntity<?> transfer(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody TransferRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        return idempotency.execute(caller.actor(), idempotencyKey, "POST /wallets/" + walletId + "/transfers", request,
                () -> ResponseEntity.status(HttpStatus.CREATED).body(walletService.transfer(walletId, caller, request)));
    }

    @PostMapping("/{walletId}/freeze")
    @PreAuthorize("hasAuthority('wallet:manage')")
    @Operation(summary = "Freeze wallet (blocks debits)")
    public WalletResponse freeze(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @Valid @RequestBody FreezeRequest request
    ) {
        return walletService.freeze(walletId, CurrentUser.of(authentication), request.reason());
    }

    @PostMapping("/{walletId}/unfreeze")
    @PreAuthorize("hasAuthority('wallet:manage')")
    @Operation(summary = "Unfreeze wallet")
    public WalletResponse unfreeze(Authentication authentication, @PathVariable @Positive Long walletId) {
        return walletService.unfreeze(walletId, CurrentUser.of(authentication));
    }
}
