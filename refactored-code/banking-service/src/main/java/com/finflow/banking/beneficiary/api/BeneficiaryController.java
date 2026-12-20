package com.finflow.banking.beneficiary.api;

import com.finflow.banking.beneficiary.api.BeneficiaryDtos.AddBeneficiaryRequest;
import com.finflow.banking.beneficiary.api.BeneficiaryDtos.BeneficiaryResponse;
import com.finflow.banking.beneficiary.api.BeneficiaryDtos.PayBeneficiaryRequest;
import com.finflow.banking.beneficiary.application.BeneficiaryService;
import com.finflow.banking.idempotency.IdempotentResult;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.transaction.api.TransactionController;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ExternalTransferResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/accounts/{accountId}/beneficiaries")
@Tag(name = "Beneficiaries", description = "Saved payees. Payment uses the simulated external-transfer rail.")
public class BeneficiaryController {

    private final BeneficiaryService beneficiaryService;

    public BeneficiaryController(BeneficiaryService beneficiaryService) {
        this.beneficiaryService = beneficiaryService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('accounts:write') or hasAuthority('accounts:manage')")
    @Operation(summary = "Save a payee on an active account the caller can use")
    public ResponseEntity<BeneficiaryResponse> add(@AuthenticationPrincipal AuthenticatedUser user,
                                                   @PathVariable Long accountId,
                                                   @Valid @RequestBody AddBeneficiaryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(beneficiaryService.add(user, accountId, request));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('accounts:read')")
    public List<BeneficiaryResponse> list(@AuthenticationPrincipal AuthenticatedUser user,
                                          @PathVariable Long accountId) {
        return beneficiaryService.list(user, accountId);
    }

    @DeleteMapping("/{beneficiaryId}")
    @PreAuthorize("hasAuthority('accounts:write') or hasAuthority('accounts:manage')")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal AuthenticatedUser user,
                                       @PathVariable Long accountId,
                                       @PathVariable Long beneficiaryId) {
        beneficiaryService.remove(user, accountId, beneficiaryId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{beneficiaryId}/transfers")
    @PreAuthorize("hasAuthority('accounts:write') or hasAuthority('accounts:manage')")
    @Operation(summary = "Pay a saved payee. Same Idempotency-Key and simulated rail as an external transfer.")
    public ResponseEntity<ExternalTransferResponse> pay(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long accountId,
            @PathVariable Long beneficiaryId,
            @RequestHeader(TransactionController.IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody PayBeneficiaryRequest request) {
        IdempotentResult<ExternalTransferResponse> result =
                beneficiaryService.pay(user, accountId, beneficiaryId, idempotencyKey, request);
        return ResponseEntity.status(result.status())
                .header(TransactionController.REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(result.body());
    }
}
