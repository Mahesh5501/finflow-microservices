package com.finflow.banking.transaction.api;

import com.finflow.banking.idempotency.IdempotentResult;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.transaction.api.dto.TransactionDtos.DepositRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ExternalTransferRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ExternalTransferResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.JournalResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ReversalRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.TransactionResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.TransferRequest;
import com.finflow.banking.transaction.api.dto.TransactionDtos.WithdrawalRequest;
import com.finflow.banking.transaction.application.TransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "Transactions", description = "Deposits, withdrawals, transfers and reversals (Idempotency-Key required)")
public class TransactionController {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final TransactionService transactionService;

    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @PostMapping("/deposits")
    @PreAuthorize("hasAuthority('accounts:write') or hasAuthority('accounts:manage')")
    @Operation(summary = "Deposit: branch cash (staff) or SIMULATED self-service deposit (own account)")
    public ResponseEntity<TransactionResponse> deposit(@AuthenticationPrincipal AuthenticatedUser user,
                                                       @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
                                                       @Valid @RequestBody DepositRequest request) {
        return respond(transactionService.deposit(user, idempotencyKey, request));
    }

    @PostMapping("/withdrawals")
    @PreAuthorize("hasAuthority('accounts:write') or hasAuthority('accounts:manage')")
    @Operation(summary = "Withdrawal (minimum balance / overdraft and daily withdrawal limit enforced)")
    public ResponseEntity<TransactionResponse> withdraw(@AuthenticationPrincipal AuthenticatedUser user,
                                                        @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
                                                        @Valid @RequestBody WithdrawalRequest request) {
        return respond(transactionService.withdraw(user, idempotencyKey, request));
    }

    @PostMapping("/transfers")
    @PreAuthorize("hasAuthority('accounts:write') or hasAuthority('accounts:manage')")
    @Operation(summary = "Internal transfer between FinFlow accounts by account number")
    public ResponseEntity<TransactionResponse> transfer(@AuthenticationPrincipal AuthenticatedUser user,
                                                        @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
                                                        @Valid @RequestBody TransferRequest request) {
        return respond(transactionService.transfer(user, idempotencyKey, request));
    }

    @PostMapping("/external-transfers")
    @PreAuthorize("hasAuthority('accounts:write') or hasAuthority('accounts:manage')")
    @Operation(summary = "External transfer over the SIMULATED rail (PENDING -> SETTLED | FAILED with auto-reversal)")
    public ResponseEntity<ExternalTransferResponse> externalTransfer(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody ExternalTransferRequest request) {
        return respond(transactionService.externalTransfer(user, idempotencyKey, request));
    }

    @GetMapping("/external-transfers/{transferId}")
    @PreAuthorize("hasAuthority('accounts:read')")
    public ExternalTransferResponse externalTransfer(@AuthenticationPrincipal AuthenticatedUser user,
                                                     @PathVariable String transferId) {
        return transactionService.getExternalTransfer(user, transferId);
    }

    @GetMapping("/{transactionId}")
    @PreAuthorize("hasAuthority('accounts:read')")
    public JournalResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String transactionId) {
        return transactionService.getTransaction(user, transactionId);
    }

    @PostMapping("/{transactionId}/reversal")
    @PreAuthorize("hasAuthority('accounts:manage')")
    @Operation(summary = "Reverse a deposit/withdrawal/internal transfer with a reversing journal")
    public ResponseEntity<JournalResponse> reverse(@AuthenticationPrincipal AuthenticatedUser user,
                                                   @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
                                                   @PathVariable String transactionId,
                                                   @Valid @RequestBody ReversalRequest request) {
        return respond(transactionService.reverse(user, idempotencyKey, transactionId, request));
    }

    static <T> ResponseEntity<T> respond(IdempotentResult<T> result) {
        return ResponseEntity.status(result.status())
                .header(REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(result.body());
    }
}
