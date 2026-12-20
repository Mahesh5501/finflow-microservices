package com.finflow.credit.billing.web;

import com.finflow.credit.billing.application.BillingRunner;
import com.finflow.credit.billing.application.CardPaymentService;
import com.finflow.credit.billing.application.StatementQueryService;
import com.finflow.credit.billing.dto.BillingRunResponse;
import com.finflow.credit.billing.dto.CardPaymentRequest;
import com.finflow.credit.billing.dto.CardPaymentResponse;
import com.finflow.credit.billing.dto.StatementResponse;
import com.finflow.credit.card.application.CardService;
import com.finflow.credit.card.dto.CardAccountResponse;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Times;
import com.finflow.credit.idempotency.IdempotencyService;
import com.finflow.credit.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;

@RestController
@Tag(name = "Card accounts, statements & payments")
@SecurityRequirement(name = "bearerAuth")
public class BillingController {

    private final CardService cards;
    private final StatementQueryService statements;
    private final CardPaymentService payments;
    private final BillingRunner billingRunner;
    private final IdempotencyService idempotency;
    private final Clock clock;

    public BillingController(CardService cards, StatementQueryService statements, CardPaymentService payments,
                             BillingRunner billingRunner, IdempotencyService idempotency, Clock clock) {
        this.cards = cards;
        this.statements = statements;
        this.payments = payments;
        this.billingRunner = billingRunner;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    @GetMapping("/api/v1/card-accounts/{id}")
    @PreAuthorize("hasAuthority('cards:read')")
    @Operation(summary = "Card account: limit, outstanding, available credit, billed balance, cards")
    public CardAccountResponse account(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return cards.getAccount(id, user);
    }

    @GetMapping("/api/v1/card-accounts/{id}/statements")
    @PreAuthorize("hasAuthority('cards:read')")
    public CursorPage<StatementResponse> statements(@PathVariable Long id,
                                                    @RequestParam(required = false) Integer limit,
                                                    @RequestParam(required = false) String cursor,
                                                    @AuthenticationPrincipal AuthenticatedUser user) {
        return statements.list(id, user, limit, cursor);
    }

    @GetMapping("/api/v1/statements/{id}")
    @PreAuthorize("hasAuthority('cards:read')")
    @Operation(summary = "Statement with its transaction lines")
    public StatementResponse statement(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return statements.get(id, user);
    }

    @PostMapping("/api/v1/card-accounts/{id}/payments")
    @PreAuthorize("hasAuthority('cards:write')")
    @Operation(summary = "Pay the card bill (MINIMUM / FULL / CUSTOM) from a core-banking account; async saga (202)")
    public ResponseEntity<Object> pay(@RequestHeader(IdempotencyService.HEADER) String idempotencyKey,
                                      @PathVariable Long id, @Valid @RequestBody CardPaymentRequest request,
                                      @AuthenticationPrincipal AuthenticatedUser user) {
        return idempotency.execute(user.actor(), idempotencyKey, "card-payment:" + id, request, HttpStatus.ACCEPTED,
                () -> payments.initiate(id, request, user));
    }

    @GetMapping("/api/v1/card-accounts/{id}/payments")
    @PreAuthorize("hasAuthority('cards:read')")
    public CursorPage<CardPaymentResponse> payments(@PathVariable Long id,
                                                    @RequestParam(required = false) Integer limit,
                                                    @RequestParam(required = false) String cursor,
                                                    @AuthenticationPrincipal AuthenticatedUser user) {
        return payments.list(id, user, limit, cursor);
    }

    @GetMapping("/api/v1/card-payments/{id}")
    @PreAuthorize("hasAuthority('cards:read')")
    public CardPaymentResponse payment(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return payments.get(id, user);
    }

    @PostMapping("/api/v1/admin/billing/run")
    @PreAuthorize("hasAuthority('cards:manage')")
    @Operation(summary = "Run the billing cycle for a date (statements + late fees); cardAccountId forces one account")
    public BillingRunResponse runBilling(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            @RequestParam(required = false) Long cardAccountId) {
        return billingRunner.run(asOf == null ? Times.today(clock) : asOf, cardAccountId);
    }
}
