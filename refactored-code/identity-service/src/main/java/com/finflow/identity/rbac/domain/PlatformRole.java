package com.finflow.identity.rbac.domain;

/**
 * Platform-wide roles carried in the JWT {@code roles} claim. Permission labels per role come from
 * {@code identity.authorization.role.<ROLE>} — never hard-coded here.
 */
public enum PlatformRole {
    CUSTOMER,
    BANK_EMPLOYEE,
    ADMIN
}
