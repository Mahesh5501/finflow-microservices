package com.finflow.identity.customer.domain;

import com.finflow.identity.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Customer lifecycle rules: PENDING_KYC → ACTIVE → SUSPENDED/BLOCKED/CLOSED. */
class CustomerStatusTransitionTest {

    @ParameterizedTest
    @CsvSource({
            "PENDING_KYC, ACTIVE",
            "PENDING_KYC, BLOCKED",
            "PENDING_KYC, CLOSED",
            "ACTIVE, SUSPENDED",
            "ACTIVE, BLOCKED",
            "ACTIVE, CLOSED",
            "SUSPENDED, ACTIVE",
            "SUSPENDED, BLOCKED",
            "SUSPENDED, CLOSED",
            "BLOCKED, ACTIVE",
            "BLOCKED, CLOSED"
    })
    void allowedTransitions(CustomerStatus from, CustomerStatus to) {
        assertTrue(from.canTransitionTo(to));
    }

    @ParameterizedTest
    @CsvSource({
            "PENDING_KYC, SUSPENDED",
            "PENDING_KYC, PENDING_KYC",
            "ACTIVE, PENDING_KYC",
            "ACTIVE, ACTIVE",
            "BLOCKED, SUSPENDED",
            "BLOCKED, PENDING_KYC"
    })
    void rejectedTransitions(CustomerStatus from, CustomerStatus to) {
        assertFalse(from.canTransitionTo(to));
    }

    @ParameterizedTest
    @EnumSource(CustomerStatus.class)
    void closedIsTerminal(CustomerStatus target) {
        assertFalse(CustomerStatus.CLOSED.canTransitionTo(target));
    }

    @Test
    void onlyBlockedAndClosedDenyLogin() {
        assertTrue(CustomerStatus.BLOCKED.deniesLogin());
        assertTrue(CustomerStatus.CLOSED.deniesLogin());
        assertFalse(CustomerStatus.SUSPENDED.deniesLogin());
        assertFalse(CustomerStatus.ACTIVE.deniesLogin());
        assertFalse(CustomerStatus.PENDING_KYC.deniesLogin());
    }

    @Test
    void activationRequiresApprovedKyc() {
        CustomerProfile profile = new CustomerProfile(1L, "Test Customer");

        ApiException ex = assertThrows(ApiException.class, () -> profile.transitionTo(CustomerStatus.ACTIVE, "manual"));
        assertEquals("KYC_NOT_APPROVED", ex.getCode());

        profile.markKycApproved();
        assertEquals(CustomerStatus.PENDING_KYC, profile.transitionTo(CustomerStatus.ACTIVE, "kyc ok"));
        assertEquals(CustomerStatus.ACTIVE, profile.getStatus());
        assertEquals("kyc ok", profile.getStatusReason());
    }

    @Test
    void invalidTransitionIsRejectedWithConflictCode() {
        CustomerProfile profile = new CustomerProfile(2L, "Test Customer");
        ApiException ex = assertThrows(ApiException.class, () -> profile.transitionTo(CustomerStatus.SUSPENDED, "nope"));
        assertEquals("INVALID_STATUS_TRANSITION", ex.getCode());
        assertEquals(CustomerStatus.PENDING_KYC, profile.getStatus());
    }

    @Test
    void closedProfileCannotBeEdited() {
        CustomerProfile profile = new CustomerProfile(3L, "Test Customer");
        profile.transitionTo(CustomerStatus.CLOSED, "customer request");

        ApiException ex = assertThrows(ApiException.class, () -> profile.updateDetails(
                "New Name", null, null, null, null, null, null, null, "IN"));
        assertEquals("CUSTOMER_CLOSED", ex.getCode());
    }
}
