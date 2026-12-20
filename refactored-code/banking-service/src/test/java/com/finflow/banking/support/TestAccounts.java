package com.finflow.banking.support;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.security.Permissions;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class TestAccounts {

    public static final Instant NOW = Instant.parse("2026-12-18T06:00:00Z");

    private TestAccounts() {
    }

    public static Account customer(long id, AccountType type, long ownerId, String minimumBalance, String overdraft) {
        Account account = Account.openCustomerAccount("50000000" + String.format("%04d", id), ownerId, type, "INR",
                new BigDecimal(minimumBalance), new BigDecimal(overdraft), new BigDecimal("50000"),
                new BigDecimal("200000"), NOW);
        ReflectionTestUtils.setField(account, "id", id);
        return account;
    }

    public static Account gl(long id, String code, Direction normal) {
        Account account = Account.openCustomerAccount("90000000" + String.format("%04d", id), null, AccountType.SAVINGS,
                "INR", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, NOW);
        ReflectionTestUtils.setField(account, "id", id);
        ReflectionTestUtils.setField(account, "type", AccountType.GL);
        ReflectionTestUtils.setField(account, "glCode", code);
        ReflectionTestUtils.setField(account, "normalBalance", normal);
        return account;
    }

    public static void setStatus(Account account, AccountStatus status) {
        ReflectionTestUtils.setField(account, "status", status);
    }

    public static AuthenticatedUser customerUser(long userId) {
        return new AuthenticatedUser(userId, "customer" + userId + "@example.com", List.of("CUSTOMER"),
                List.of(Permissions.ACCOUNTS_READ, Permissions.ACCOUNTS_WRITE), "ACTIVE");
    }

    public static AuthenticatedUser employeeUser(long userId) {
        return new AuthenticatedUser(userId, "staff" + userId + "@example.com", List.of("BANK_EMPLOYEE"),
                List.of(Permissions.ACCOUNTS_READ, Permissions.ACCOUNTS_MANAGE), null);
    }
}
