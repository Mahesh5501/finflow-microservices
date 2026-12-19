package com.finflow.identity.security;

import com.finflow.identity.organization.domain.OrgRole;
import com.finflow.identity.rbac.domain.PlatformRole;
import jakarta.annotation.PostConstruct;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Single place for JWT permission labels: loads {@code identity.authorization.role.*} (platform roles)
 * and {@code identity.authorization.org-role.*} (merchant org roles), validates at startup.
 */
@Validated
@Component
@ConfigurationProperties(prefix = "identity.authorization")
public class AuthorizationProperties {

    /** Extra permission every active merchant-org member receives. */
    public static final String MERCHANT_PERMISSION = "commerce:merchant";

    @NotEmpty
    private Map<String, String> role = new HashMap<>();

    @NotEmpty
    private Map<String, String> orgRole = new HashMap<>();

    @PostConstruct
    void requireEveryRole() {
        for (PlatformRole platformRole : PlatformRole.values()) {
            if (rolePermissions(platformRole).isEmpty()) {
                throw new IllegalStateException("Missing or empty identity.authorization.role." + platformRole.name());
            }
        }
        for (OrgRole orgRoleValue : OrgRole.values()) {
            if (rolePermissions(orgRoleValue).isEmpty()) {
                throw new IllegalStateException("Missing or empty identity.authorization.org-role." + orgRoleValue.name());
            }
        }
    }

    public List<String> rolePermissions(PlatformRole platformRole) {
        return platformRole == null ? List.of() : lookup(role, platformRole.name());
    }

    public List<String> rolePermissions(OrgRole orgRoleValue) {
        return orgRoleValue == null ? List.of() : lookup(orgRole, orgRoleValue.name());
    }

    public boolean roleGrants(OrgRole orgRoleValue, String permission) {
        if (permission == null || permission.isBlank()) {
            return false;
        }
        String normalized = permission.trim();
        return rolePermissions(orgRoleValue).stream().anyMatch(p -> p.equalsIgnoreCase(normalized));
    }

    public Map<String, String> getRole() {
        return role;
    }

    public void setRole(Map<String, String> role) {
        this.role = role;
    }

    public Map<String, String> getOrgRole() {
        return orgRole;
    }

    public void setOrgRole(Map<String, String> orgRole) {
        this.orgRole = orgRole;
    }

    /** Map keys may arrive lower-cased from env-var binding, so match case-insensitively. */
    private static List<String> lookup(Map<String, String> source, String key) {
        String csv = source.get(key);
        if (csv == null) {
            csv = source.entrySet().stream()
                    .filter(entry -> entry.getKey().toUpperCase(Locale.ROOT).replace('-', '_').equals(key))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
        }
        return splitCsv(csv);
    }

    private static List<String> splitCsv(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
