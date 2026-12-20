package com.finflow.identity.rbac.dto;

import com.finflow.identity.rbac.domain.PlatformRole;

import java.util.List;

/** Platform roles of one user plus the permissions those roles resolve to (org roles excluded). */
public record UserRolesResponse(Long userId, List<PlatformRole> roles, List<String> permissions) {
}
