package com.finflow.credit.card.web;

import com.finflow.credit.card.application.CardLimitService;
import com.finflow.credit.card.application.CardService;
import com.finflow.credit.card.application.CardTransactionService;
import com.finflow.credit.card.dto.ActivateCardRequest;
import com.finflow.credit.card.dto.BlockCardRequest;
import com.finflow.credit.card.dto.BlockCardResponse;
import com.finflow.credit.card.dto.CardResponse;
import com.finflow.credit.card.dto.CardTransactionResponse;
import com.finflow.credit.card.dto.LimitChangeRequest;
import com.finflow.credit.card.dto.LimitRequestResponse;
import com.finflow.credit.card.dto.PinChangeResponse;
import com.finflow.credit.card.dto.PinRequest;
import com.finflow.credit.card.dto.PurchaseRequest;
import com.finflow.credit.card.dto.RefundRequest;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.dispute.DisputeDtos.OpenDisputeRequest;
import com.finflow.credit.dispute.DisputeService;
import com.finflow.credit.idempotency.IdempotencyService;
import com.finflow.credit.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cards")
@Tag(name = "Cards")
@SecurityRequirement(name = "bearerAuth")
public class CardController {

    private final CardService cards;
    private final CardLimitService limits;
    private final CardTransactionService transactions;
    private final DisputeService disputes;
    private final IdempotencyService idempotency;

    public CardController(CardService cards, CardLimitService limits, CardTransactionService transactions,
                          DisputeService disputes, IdempotencyService idempotency) {
        this.cards = cards;
        this.limits = limits;
        this.transactions = transactions;
        this.disputes = disputes;
        this.idempotency = idempotency;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('cards:read')")
    @Operation(summary = "List own cards (cards:manage may filter by customerUserId)")
    public CursorPage<CardResponse> list(@RequestParam(required = false) Long customerUserId,
                                         @RequestParam(required = false) Integer limit,
                                         @RequestParam(required = false) String cursor,
                                         @AuthenticationPrincipal AuthenticatedUser user) {
        return cards.list(user, customerUserId, limit, cursor);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('cards:read')")
    public CardResponse get(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return cards.get(id, user);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('cards:write')")
    @Operation(summary = "Activate an issued card by confirming last4 and expiry")
    public CardResponse activate(@PathVariable Long id, @Valid @RequestBody ActivateCardRequest request,
                                 @AuthenticationPrincipal AuthenticatedUser user) {
        return cards.activate(id, request, user);
    }

    @PostMapping("/{id}/pin")
    @PreAuthorize("hasAuthority('cards:write')")
    @Operation(summary = "Set (first time) or change the PIN; 3 wrong current PINs lock the card (PIN_LOCKED)")
    public PinChangeResponse pin(@PathVariable Long id, @Valid @RequestBody PinRequest request,
                                 @AuthenticationPrincipal AuthenticatedUser user) {
        return cards.setPin(id, request, user);
    }

    @PostMapping("/{id}/pin/unlock")
    @PreAuthorize("hasAuthority('cards:manage')")
    @Operation(summary = "Employee unlock of a PIN_LOCKED card (customer must set a new PIN)")
    public CardResponse unlockPin(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return cards.unlockPin(id, user);
    }

    @PostMapping("/{id}/block")
    @PreAuthorize("hasAuthority('cards:write')")
    @Operation(summary = "Block a card: TEMPORARY (reversible) or LOST/STOLEN (permanent, replacement issued)")
    public BlockCardResponse block(@PathVariable Long id, @Valid @RequestBody BlockCardRequest request,
                                   @AuthenticationPrincipal AuthenticatedUser user) {
        return cards.block(id, request, user);
    }

    @PostMapping("/{id}/unblock")
    @PreAuthorize("hasAuthority('cards:write')")
    public CardResponse unblock(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return cards.unblock(id, user);
    }

    @PostMapping("/{id}/limit-requests")
    @PreAuthorize("hasAuthority('cards:write')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Request a credit limit change (decided by an employee)")
    public LimitRequestResponse requestLimit(@PathVariable Long id, @Valid @RequestBody LimitChangeRequest request,
                                             @AuthenticationPrincipal AuthenticatedUser user) {
        return limits.request(id, request, user);
    }

    @PostMapping("/{id}/transactions")
    @PreAuthorize("hasAuthority('cards:write')")
    @Operation(summary = "Post a purchase; idempotent on merchantReference (201 new, 200 duplicate)")
    public ResponseEntity<CardTransactionResponse> purchase(@PathVariable Long id,
                                                            @Valid @RequestBody PurchaseRequest request,
                                                            @AuthenticationPrincipal AuthenticatedUser user) {
        CardTransactionService.PostingResult result = transactions.purchase(id, request, user);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.transaction());
    }

    @GetMapping("/{id}/transactions")
    @PreAuthorize("hasAuthority('cards:read')")
    public CursorPage<CardTransactionResponse> transactions(@PathVariable Long id,
                                                            @RequestParam(required = false) Integer limit,
                                                            @RequestParam(required = false) String cursor,
                                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return transactions.list(id, user, limit, cursor);
    }

    @PostMapping("/{id}/transactions/{transactionId}/refunds")
    @PreAuthorize("hasAuthority('cards:write')")
    @Operation(summary = "Refund (full or partial) a purchase; idempotent on merchantReference")
    public ResponseEntity<CardTransactionResponse> refund(@PathVariable Long id, @PathVariable Long transactionId,
                                                          @Valid @RequestBody RefundRequest request,
                                                          @AuthenticationPrincipal AuthenticatedUser user) {
        CardTransactionService.PostingResult result = transactions.refund(id, transactionId, request, user);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.transaction());
    }

    @PostMapping("/{id}/transactions/{transactionId}/disputes")
    @PreAuthorize("hasAuthority('cards:write')")
    @Operation(summary = "Dispute a purchase; posts a provisional DISPUTE_CREDIT")
    public ResponseEntity<Object> dispute(@RequestHeader(IdempotencyService.HEADER) String idempotencyKey,
                                          @PathVariable Long id, @PathVariable Long transactionId,
                                          @Valid @RequestBody OpenDisputeRequest request,
                                          @AuthenticationPrincipal AuthenticatedUser user) {
        return idempotency.execute(user.actor(), idempotencyKey, "dispute:" + id + ":" + transactionId, request,
                HttpStatus.CREATED, () -> disputes.open(id, transactionId, request, user));
    }
}
