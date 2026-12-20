package com.finflow.identity.security;

import com.finflow.identity.organization.domain.OrgRole;
import com.finflow.identity.rbac.domain.PlatformRole;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * Resolves the JWT {@code permissions} claim: union of platform-role permissions plus active
 * merchant-org role permissions; any org membership additionally grants {@code commerce:merchant}.
 * Output is sorted and de-duplicated so tokens are deterministic.
 */
@Component
public class PermissionResolver {

    private final AuthorizationProperties authorizationProperties;

    public PermissionResolver(AuthorizationProperties authorizationProperties) {
        this.authorizationProperties = authorizationProperties;
    }

    public List<String> resolve(Collection<PlatformRole> roles, Collection<OrgRole> orgRoles) {
        TreeSet<String> permissions = new TreeSet<>();
        for (PlatformRole role : roles) {
            permissions.addAll(authorizationProperties.rolePermissions(role));
        }
        for (OrgRole orgRole : orgRoles) {
            permissions.addAll(authorizationProperties.rolePermissions(orgRole));
            permissions.add(AuthorizationProperties.MERCHANT_PERMISSION);
        }
        return List.copyOf(permissions);
    }
}
