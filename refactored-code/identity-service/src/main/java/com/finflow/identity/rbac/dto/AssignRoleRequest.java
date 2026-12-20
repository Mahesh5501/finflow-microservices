package com.finflow.identity.rbac.dto;

import com.finflow.identity.rbac.domain.PlatformRole;
import jakarta.validation.constraints.NotNull;

public record AssignRoleRequest(@NotNull PlatformRole role) {
}
