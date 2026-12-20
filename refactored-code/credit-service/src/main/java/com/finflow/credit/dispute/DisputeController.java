package com.finflow.credit.dispute;

import com.finflow.credit.common.CursorPage;
import com.finflow.credit.dispute.DisputeDtos.DisputeResponse;
import com.finflow.credit.dispute.DisputeDtos.ResolveDisputeRequest;
import com.finflow.credit.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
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
@RequestMapping("/api/v1/disputes")
@Tag(name = "Disputes")
@SecurityRequirement(name = "bearerAuth")
public class DisputeController {

    private final DisputeService disputes;

    public DisputeController(DisputeService disputes) {
        this.disputes = disputes;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('cards:read')")
    public CursorPage<DisputeResponse> list(@RequestParam(required = false) Dispute.Status status,
                                            @RequestParam(required = false) Integer limit,
                                            @RequestParam(required = false) String cursor,
                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return disputes.list(user, status, limit, cursor);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('cards:read')")
    public DisputeResponse get(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return disputes.get(id, user);
    }

    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAuthority('cards:manage')")
    @Operation(summary = "Resolve a dispute: WON keeps the provisional credit, LOST posts DISPUTE_REVERSAL")
    public DisputeResponse resolve(@PathVariable Long id, @Valid @RequestBody ResolveDisputeRequest request,
                                   @AuthenticationPrincipal AuthenticatedUser user) {
        return disputes.resolve(id, request, user);
    }
}
