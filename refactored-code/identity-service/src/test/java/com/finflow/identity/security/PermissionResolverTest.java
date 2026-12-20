package com.finflow.identity.security;

import com.finflow.identity.organization.domain.OrgRole;
import com.finflow.identity.rbac.domain.PlatformRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Role → permission mapping must match blueprint section 3 exactly. Uses the Spring-bound
 * {@code identity.authorization.*} configuration (test properties mirror main).
 */
@SpringBootTest
class PermissionResolverTest {

    private static final Set<String> CUSTOMER = Set.of(
            "profile:read", "profile:write", "accounts:read", "accounts:write", "cards:read", "cards:write",
            "loans:read", "loans:write", "wallet:read", "wallet:write", "commerce:read", "commerce:write",
            "notifications:read", "notifications:write", "chat:read", "chat:write", "stream:read", "stream:write");

    private static final Set<String> CUSTOMER_READ = Set.of(
            "profile:read", "accounts:read", "cards:read", "loans:read", "wallet:read", "commerce:read", "notifications:read");

    private static final Set<String> EMPLOYEE_EXTRA = Set.of(
            "kyc:review", "accounts:manage", "cards:manage", "loans:manage", "wallet:manage", "customers:read");

    private static final Set<String> ADMIN_EXTRA = Set.of("admin:all", "audit:read", "customers:manage");

    @Autowired
    private PermissionResolver permissionResolver;

    @Test
    void customerGetsExactlyTheBlueprintPermissions() {
        assertEquals(new TreeSet<>(CUSTOMER), new TreeSet<>(permissionResolver.resolve(List.of(PlatformRole.CUSTOMER), List.of())));
    }

    @Test
    void bankEmployeeGetsCustomerReadPermissionsPlusStaffPermissions() {
        Set<String> expected = new TreeSet<>(CUSTOMER_READ);
        expected.addAll(EMPLOYEE_EXTRA);
        List<String> actual = permissionResolver.resolve(List.of(PlatformRole.BANK_EMPLOYEE), List.of());

        assertEquals(expected, new TreeSet<>(actual));
        assertFalse(actual.contains("profile:write"));
        assertFalse(actual.contains("admin:all"));
        assertFalse(actual.contains("customers:manage"));
    }

    @Test
    void adminGetsEverythingAboveAndAdminPermissions() {
        Set<String> expected = new TreeSet<>(CUSTOMER);
        expected.addAll(EMPLOYEE_EXTRA);
        expected.addAll(ADMIN_EXTRA);

        assertEquals(expected, new TreeSet<>(permissionResolver.resolve(List.of(PlatformRole.ADMIN), List.of())));
    }

    @Test
    void orgRolesAddTheirPermissionsAndCommerceMerchant() {
        List<String> merchantAdmin = permissionResolver.resolve(List.of(PlatformRole.CUSTOMER), List.of(OrgRole.ORG_ADMIN));
        assertTrue(merchantAdmin.contains("org:manage"));
        assertTrue(merchantAdmin.contains("members:manage"));
        assertTrue(merchantAdmin.contains("commerce:merchant"));

        List<String> member = permissionResolver.resolve(List.of(), List.of(OrgRole.MEMBER));
        assertTrue(member.contains("commerce:merchant"));
        assertFalse(member.contains("org:manage"));
    }

    @Test
    void noOrgMembershipMeansNoMerchantPermission() {
        assertFalse(permissionResolver.resolve(List.of(PlatformRole.CUSTOMER), List.of()).contains("commerce:merchant"));
    }

    @Test
    void permissionsAreSortedAndDeduplicated() {
        List<String> permissions = permissionResolver.resolve(
                List.of(PlatformRole.CUSTOMER, PlatformRole.BANK_EMPLOYEE), List.of(OrgRole.MEMBER, OrgRole.FINANCE_OPERATOR));
        assertEquals(new TreeSet<>(permissions).stream().toList(), permissions);
    }
}
