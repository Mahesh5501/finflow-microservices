package com.finflow.wallet.saga;

import com.finflow.wallet.idempotency.IdempotencyService;
import com.finflow.wallet.saga.dto.BankTransferRequest;
import com.finflow.wallet.saga.dto.SagaResponse;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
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
import org.springframework.web.bind.annotation.RestController;

/** Bank↔wallet saga endpoints. Both POSTs return 202 with the PENDING saga; poll the GET for the outcome. */
@RestController
@RequestMapping("/api/v1/wallets/{walletId}")
@Validated
@Tag(name = "Bank transfers (saga)")
public class BankTransferController {

    private final BankSagaService sagaService;
    private final IdempotencyService idempotency;

    public BankTransferController(BankSagaService sagaService, IdempotencyService idempotency) {
        this.sagaService = sagaService;
        this.idempotency = idempotency;
    }

    @PostMapping("/load-from-bank")
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Load wallet from a core-banking account (async saga)")
    public ResponseEntity<?> load(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody BankTransferRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        return idempotency.execute(caller.actor(), idempotencyKey, "POST /wallets/" + walletId + "/load-from-bank", request,
                () -> ResponseEntity.status(HttpStatus.ACCEPTED).body(sagaService.requestLoad(walletId, caller, request)));
    }

    @PostMapping("/unload-to-bank")
    @PreAuthorize("hasAuthority('wallet:write')")
    @Operation(summary = "Unload wallet to a core-banking account (async saga with compensation)")
    public ResponseEntity<?> unload(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody BankTransferRequest request
    ) {
        AuthenticatedUser caller = CurrentUser.of(authentication);
        return idempotency.execute(caller.actor(), idempotencyKey, "POST /wallets/" + walletId + "/unload-to-bank", request,
                () -> ResponseEntity.status(HttpStatus.ACCEPTED).body(sagaService.requestUnload(walletId, caller, request)));
    }

    @GetMapping("/bank-transfers/{sagaId}")
    @PreAuthorize("hasAuthority('wallet:read')")
    @Operation(summary = "Bank transfer saga status")
    public SagaResponse status(
            Authentication authentication,
            @PathVariable @Positive Long walletId,
            @PathVariable @Pattern(regexp = "[0-9a-fA-F-]{36}") String sagaId
    ) {
        return sagaService.get(walletId, sagaId, CurrentUser.of(authentication));
    }
}
