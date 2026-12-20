package com.finflow.credit.card.web;

import com.finflow.credit.card.application.CardApplicationService;
import com.finflow.credit.card.domain.CardApplicationStatus;
import com.finflow.credit.card.dto.ApproveApplicationRequest;
import com.finflow.credit.card.dto.CardApplicationRequest;
import com.finflow.credit.card.dto.CardApplicationResponse;
import com.finflow.credit.card.dto.RejectRequest;
import com.finflow.credit.common.CursorPage;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/card-applications")
@Tag(name = "Card applications")
@SecurityRequirement(name = "bearerAuth")
public class CardApplicationController {

    private final CardApplicationService service;
    private final IdempotencyService idempotency;

    public CardApplicationController(CardApplicationService service, IdempotencyService idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('cards:write')")
    @Operation(summary = "Apply for a credit card (simulated bureau scoring, auto-decision and issuance)")
    public ResponseEntity<Object> apply(@RequestHeader(IdempotencyService.HEADER) String idempotencyKey,
                                        @Valid @RequestBody CardApplicationRequest request,
                                        @AuthenticationPrincipal AuthenticatedUser user) {
        return idempotency.execute(user.actor(), idempotencyKey, "card-application", request, HttpStatus.CREATED,
                () -> service.apply(request, user));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('cards:read')")
    @Operation(summary = "List own applications (cards:manage sees all; filter status=MANUAL_REVIEW for the queue)")
    public CursorPage<CardApplicationResponse> list(@RequestParam(required = false) CardApplicationStatus status,
                                                    @RequestParam(required = false) Integer limit,
                                                    @RequestParam(required = false) String cursor,
                                                    @AuthenticationPrincipal AuthenticatedUser user) {
        return service.list(user, status, limit, cursor);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('cards:read')")
    public CardApplicationResponse get(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return service.get(id, user);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('cards:manage')")
    @Operation(summary = "Employee approval of a MANUAL_REVIEW application (issues the card)")
    public CardApplicationResponse approve(@PathVariable Long id,
                                           @Valid @RequestBody(required = false) ApproveApplicationRequest request,
                                           @AuthenticationPrincipal AuthenticatedUser user) {
        return service.approve(id, request, user);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('cards:manage')")
    public CardApplicationResponse reject(@PathVariable Long id, @Valid @RequestBody RejectRequest request,
                                          @AuthenticationPrincipal AuthenticatedUser user) {
        return service.reject(id, request, user);
    }
}
