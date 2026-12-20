package com.finflow.credit.card.web;

import com.finflow.credit.card.application.CardTransactionService;
import com.finflow.credit.card.dto.CardTransactionResponse;
import com.finflow.credit.card.dto.PurchaseRequest;
import com.finflow.credit.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Simulated card-network authorisation entry point; protected by {@code X-Internal-Token}. */
@RestController
@RequestMapping("/internal/v1/cards")
@Tag(name = "Internal")
@SecurityRequirement(name = "internalToken")
public class InternalCardController {

    private final CardTransactionService transactions;

    public InternalCardController(CardTransactionService transactions) {
        this.transactions = transactions;
    }

    @PostMapping("/{id}/authorizations")
    @Operation(summary = "Authorise and post a card purchase from the (simulated) card network")
    public ResponseEntity<CardTransactionResponse> authorize(@PathVariable Long id,
                                                             @Valid @RequestBody PurchaseRequest request) {
        CardTransactionService.PostingResult result = transactions.purchase(id, request, AuthenticatedUser.internal());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.transaction());
    }
}
