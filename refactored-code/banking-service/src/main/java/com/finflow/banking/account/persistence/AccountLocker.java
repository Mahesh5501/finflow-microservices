package com.finflow.banking.account.persistence;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.common.BankingException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Acquires {@code SELECT ... FOR UPDATE} on an account row and refreshes its state, even when the entity is
 * already managed in the current persistence context (a plain locking query would return the stale instance).
 */
@Component
public class AccountLocker {

    @PersistenceContext
    private EntityManager entityManager;

    @Transactional(propagation = Propagation.MANDATORY)
    public Account lock(Long accountId) {
        try {
            // Pending in-memory changes would otherwise be discarded by refresh().
            entityManager.flush();
            Account reference = entityManager.getReference(Account.class, accountId);
            entityManager.refresh(reference, LockModeType.PESSIMISTIC_WRITE);
            return reference;
        } catch (EntityNotFoundException ex) {
            throw BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found");
        }
    }
}
