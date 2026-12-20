package com.finflow.wallet.wallet.api.integration;

import com.finflow.wallet.idempotency.IdempotencyService;
import com.finflow.wallet.merchant.MerchantPaymentService;
import com.finflow.wallet.merchant.dto.CaptureRequest;
import com.finflow.wallet.merchant.dto.PaymentResponse;
import com.finflow.wallet.merchant.dto.RefundRequest;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.security.CurrentUser;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.dto.MoneyRequest;
import com.finflow.wallet.wallet.dto.TransactionResponse;
import com.finflow.wallet.wallet.dto.WalletResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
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
 * Integration API used by commerce-service with the caller's JWT.
 * <p>Backward-compatible contract (paths, request and response shapes unchanged):
 * {@code GET /users/{userId}/wallet}, {@code GET /wallets/{walletId}}, {@code POST /wallets/{walletId}/withdrawals},
 * {@code POST /wallets/{walletId}/deposits}, {@code GET /wallets/{walletId}/transactions}. Errors keep a top-level
 * {@code code}; business declines on withdrawals stay 422.
 * <p>Added: order-level capture (idempotent on {@code orderId}) and capped full/partial refunds.
 */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Integration (commerce)")
public class IntegrationWalletController {

    private final WalletService walletService;
    private final MerchantPaymentService paymentService;
    private final IdempotencyService idempotency;

    public IntegrationWalletController(
            WalletService walletService,
            MerchantPaymentService paymentService,
            IdempotencyService idempotency
    ) {
        this.walletService = walletService;
        this.paymentService = paymentService;
        this.idempotency = idempotency;
    }

    @GetMapping("/users/{userId}/wallet")
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "Wallet of a user (self, or wallet:manage); default currency unless ?currency=")
    public WalletResponse getWalletByUser(
            Authentication authentication,
            @PathVariable @Positive Long userId,
            @RequestParam(required = false) String currency
    ) {
        return walletService.getWalletByUser(userId, currency, CurrentUser.of(authentication));
    }

    @GetMapping("/wallets/{walletId}")
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "Wallet by id (owner or wallet:manage)")
    public WalletResponse getWalletById(Authentication authentication, @PathVariable @Positive Long walletId) {
        return walletService.getWallet(walletId, CurrentUser.of(authentication));
    }

    @PostMapping("/wallets/{walletId}/withdrawals")
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Legacy commerce charge (DR wallet / CR merchant settlement)")
    public ResponseEntity<?> withdraw(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody MoneyRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        String key = IdempotencyService.validateKey(idempotencyKey);
        return idempotency.execute(caller.actor(), key, "POST /wallets/" + walletId + "/withdrawals", request,
                () -> ResponseEntity.ok(walletService.legacyWithdraw(walletId, caller, request.amount(), key)));
    }

    @PostMapping("/wallets/{walletId}/deposits")
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Legacy commerce refund (DR merchant settlement / CR wallet)")
    public ResponseEntity<?> deposit(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody MoneyRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        String key = IdempotencyService.validateKey(idempotencyKey);
        return idempotency.execute(caller.actor(), key, "POST /wallets/" + walletId + "/deposits", request,
                () -> ResponseEntity.ok(walletService.legacyDeposit(walletId, caller, request.amount(), key)));
    }

    @GetMapping("/wallets/{walletId}/transactions")
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "Latest 100 wallet transactions (legacy flat list; prefer /history)")
    public List<TransactionResponse> transactions(Authentication authentication, @PathVariable @Positive Long walletId) {
        return walletService.legacyTransactions(walletId, CurrentUser.of(authentication));
    }

    @PostMapping("/wallets/{walletId}/payments")
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Capture a merchant payment for an order (idempotent on orderId + Idempotency-Key)")
    public ResponseEntity<?> capture(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CaptureRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        return idempotency.execute(caller.actor(), idempotencyKey, "POST /wallets/" + walletId + "/payments", request, () -> {
            PaymentResponse response = paymentService.capture(walletId, caller, request);
            HttpStatus status = Boolean.TRUE.equals(response.replayed()) ? HttpStatus.OK : HttpStatus.CREATED;
            return ResponseEntity.status(status).body(response);
        });
    }

    @GetMapping("/payments/orders/{orderId}")
    @PreAuthorize("hasAuthority('wallet:read') or hasAuthority('commerce:merchant')")
    @Operation(summary = "Payment for an order (customer, merchant of the order, or wallet:manage)")
    public PaymentResponse payment(
            Authentication authentication,
            @PathVariable @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._:-]+") String orderId
    ) {
        return paymentService.get(orderId, CurrentUser.of(authentication));
    }

    @PostMapping("/payments/orders/{orderId}/refunds")
    @PreAuthorize("hasAuthority('wallet:write') or hasAuthority('commerce:merchant') or hasAuthority('wallet:manage')")
    @Operation(summary = "Full or partial refund; total refunds never exceed the captured amount")
    public ResponseEntity<?> refund(
            Authentication authentication,
            @PathVariable @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._:-]+") String orderId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody RefundRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        String key = IdempotencyService.validateKey(idempotencyKey);
        return idempotency.execute(caller.actor(), key, "POST /payments/orders/" + orderId + "/refunds", request,
                () -> ResponseEntity.status(HttpStatus.CREATED).body(paymentService.refund(orderId, caller, request, key)));
    }
}
