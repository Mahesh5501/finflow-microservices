package com.finflow.identity.rbac.api;

import com.finflow.identity.common.pagination.CursorPage;
import com.finflow.identity.organization.audit.application.AuditService;
import com.finflow.identity.organization.audit.dto.AuditLogResponse;
import com.finflow.identity.rbac.application.RoleService;
import com.finflow.identity.rbac.domain.PlatformRole;
import com.finflow.identity.rbac.dto.AssignRoleRequest;
import com.finflow.identity.rbac.dto.UserRolesResponse;
import com.finflow.identity.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Platform administration: role assignment ({@code admin:all}) and the global audit trail ({@code audit:read}). */
@Tag(name = "Admin")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final RoleService roleService;
    private final AuditService auditService;

    public AdminController(RoleService roleService, AuditService auditService) {
        this.roleService = roleService;
        this.auditService = auditService;
    }

    @Operation(summary = "Platform roles of a user")
    @GetMapping("/users/{userId}/roles")
    @PreAuthorize("hasAuthority('admin:all')")
    public UserRolesResponse roles(@PathVariable Long userId) {
        return roleService.describe(userId);
    }

    @Operation(summary = "Grant a platform role (idempotent)")
    @PostMapping("/users/{userId}/roles")
    @PreAuthorize("hasAuthority('admin:all')")
    public UserRolesResponse assign(Authentication authentication, @PathVariable Long userId,
                                    @Valid @RequestBody AssignRoleRequest request) {
        return roleService.assign(caller(authentication).userId(), userId, request.role());
    }

    @Operation(summary = "Revoke a platform role (revokes the user's refresh sessions)")
    @DeleteMapping("/users/{userId}/roles/{role}")
    @PreAuthorize("hasAuthority('admin:all')")
    public UserRolesResponse revoke(Authentication authentication, @PathVariable Long userId, @PathVariable PlatformRole role) {
        return roleService.revoke(caller(authentication).userId(), userId, role);
    }

    @Operation(summary = "Global audit log (cursor pagination)")
    @GetMapping("/audit")
    @PreAuthorize("hasAuthority('audit:read')")
    public CursorPage<AuditLogResponse> audit(
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor
    ) {
        return auditService.listAll(limit, cursor);
    }

    private static AuthenticatedUser caller(Authentication authentication) {
        return (AuthenticatedUser) authentication.getPrincipal();
    }
}
