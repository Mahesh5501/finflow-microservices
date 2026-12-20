package com.finflow.identity.rbac.application;

import com.finflow.identity.auth.persistence.RefreshTokenRepository;
import com.finflow.identity.auth.persistence.UserRepository;
import com.finflow.identity.exception.ApiException;
import com.finflow.identity.organization.audit.application.AuditService;
import com.finflow.identity.rbac.domain.PlatformRole;
import com.finflow.identity.rbac.domain.UserRole;
import com.finflow.identity.rbac.dto.UserRolesResponse;
import com.finflow.identity.rbac.persistence.UserRoleRepository;
import com.finflow.identity.security.PermissionResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Platform role administration ({@code admin:all}). Changes take effect on the user's next token
 * issue; revocation also kills refresh sessions so the downgrade applies within one access-token TTL.
 */
@Slf4j
@Service
public class RoleService {

    private final UserRoleRepository userRoleRepository;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PermissionResolver permissionResolver;
    private final AuditService auditService;

    public RoleService(
            UserRoleRepository userRoleRepository,
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PermissionResolver permissionResolver,
            AuditService auditService
    ) {
        this.userRoleRepository = userRoleRepository;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.permissionResolver = permissionResolver;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<PlatformRole> rolesOf(Long userId) {
        return userRoleRepository.findByUserIdOrderByRoleAsc(userId).stream()
                .map(UserRole::getRole)
                .sorted()
                .toList();
    }

    /**
     * Idempotent grant without audit actor (registration / bootstrap).
     * @return true when the role was newly granted
     */
    @Transactional
    public boolean ensureRole(Long userId, PlatformRole role) {
        if (userRoleRepository.existsByUserIdAndRole(userId, role)) {
            return false;
        }
        userRoleRepository.save(new UserRole(userId, role, null));
        return true;
    }

    @Transactional(readOnly = true)
    public UserRolesResponse describe(Long userId) {
        requireUser(userId);
        List<PlatformRole> roles = rolesOf(userId);
        return new UserRolesResponse(userId, roles, permissionResolver.resolve(roles, List.of()));
    }

    @Transactional
    public UserRolesResponse assign(Long actorUserId, Long userId, PlatformRole role) {
        requireUser(userId);
        if (!userRoleRepository.existsByUserIdAndRole(userId, role)) {
            userRoleRepository.save(new UserRole(userId, role, actorUserId));
            auditService.record(actorUserId, null, "ROLE_GRANTED", "USER", String.valueOf(userId), "role=" + role);
            log.info("Role granted userId={} role={} by={}", userId, role, actorUserId);
        }
        return describe(userId);
    }

    @Transactional
    public UserRolesResponse revoke(Long actorUserId, Long userId, PlatformRole role) {
        requireUser(userId);
        UserRole assignment = userRoleRepository.findByUserIdAndRole(userId, role)
                .orElseThrow(() -> ApiException.notFound("ROLE_NOT_ASSIGNED", "User does not have role " + role));
        if (role == PlatformRole.ADMIN && userRoleRepository.countByRole(PlatformRole.ADMIN) <= 1) {
            throw ApiException.conflict("LAST_ADMIN", "Cannot revoke the last ADMIN role");
        }
        userRoleRepository.delete(assignment);
        refreshTokenRepository.revokeAllForUser(userId);
        auditService.record(actorUserId, null, "ROLE_REVOKED", "USER", String.valueOf(userId), "role=" + role);
        log.info("Role revoked userId={} role={} by={}", userId, role, actorUserId);
        return describe(userId);
    }

    private void requireUser(Long userId) {
        if (!userRepository.existsById(userId)) {
            throw ApiException.notFound("USER_NOT_FOUND", "User not found: " + userId);
        }
    }
}
