package com.finflow.wallet.support;

import com.finflow.wallet.security.AuthenticatedUser;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;

import java.util.List;

public final class TestUsers {

    public static final List<String> CUSTOMER_PERMISSIONS = List.of("wallet:read", "wallet:write");

    private TestUsers() {
    }

    public static AuthenticatedUser customer(long userId) {
        return new AuthenticatedUser(userId, "u" + userId + "@example.com", List.of("CUSTOMER"),
                CUSTOMER_PERMISSIONS, List.of(), "ACTIVE");
    }

    public static AuthenticatedUser restrictedCustomer(long userId) {
        return new AuthenticatedUser(userId, "u" + userId + "@example.com", List.of("CUSTOMER"),
                CUSTOMER_PERMISSIONS, List.of(), "PENDING_KYC");
    }

    public static AuthenticatedUser employee(long userId) {
        return new AuthenticatedUser(userId, "e" + userId + "@example.com", List.of("BANK_EMPLOYEE"),
                List.of("wallet:read", "wallet:manage"), List.of(), "ACTIVE");
    }

    public static AuthenticatedUser merchant(long userId, long orgId) {
        return new AuthenticatedUser(userId, "m" + userId + "@example.com", List.of("CUSTOMER"),
                List.of("wallet:read", "commerce:merchant"), List.of(orgId), "ACTIVE");
    }

    public static UsernamePasswordAuthenticationToken token(AuthenticatedUser user) {
        return new UsernamePasswordAuthenticationToken(user, null,
                AuthorityUtils.createAuthorityList(user.permissions().toArray(String[]::new)));
    }
}
