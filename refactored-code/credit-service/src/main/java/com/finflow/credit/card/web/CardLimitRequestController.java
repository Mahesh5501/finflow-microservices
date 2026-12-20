package com.finflow.credit.card.web;

import com.finflow.credit.card.application.CardLimitService;
import com.finflow.credit.card.domain.LimitRequestStatus;
import com.finflow.credit.card.dto.LimitDecisionRequest;
import com.finflow.credit.card.dto.LimitRequestResponse;
import com.finflow.credit.card.dto.RejectRequest;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/card-limit-requests")
@Tag(name = "Card limit requests")
@SecurityRequirement(name = "bearerAuth")
public class CardLimitRequestController {

    private final CardLimitService limits;

    public CardLimitRequestController(CardLimitService limits) {
        this.limits = limits;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('cards:read')")
    public CursorPage<LimitRequestResponse> list(@RequestParam(required = false) LimitRequestStatus status,
                                                 @RequestParam(required = false) Integer limit,
                                                 @RequestParam(required = false) String cursor,
                                                 @AuthenticationPrincipal AuthenticatedUser user) {
        return limits.list(user, status, limit, cursor);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('cards:manage')")
    public LimitRequestResponse approve(@PathVariable Long id,
                                        @Valid @RequestBody(required = false) LimitDecisionRequest request,
                                        @AuthenticationPrincipal AuthenticatedUser user) {
        return limits.approve(id, request, user);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('cards:manage')")
    public LimitRequestResponse reject(@PathVariable Long id, @Valid @RequestBody RejectRequest request,
                                       @AuthenticationPrincipal AuthenticatedUser user) {
        return limits.reject(id, request, user);
    }
}
