package com.finflow.banking.customer;

import com.finflow.banking.common.BankingException;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.security.AuthenticatedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;

/**
 * Blocks new money operations for BLOCKED/SUSPENDED customers using both the JWT {@code customerStatus} claim
 * (caller) and the locally projected identity status (any account owner).
 */
@Service
public class CustomerStatusService {

    private static final Logger log = LoggerFactory.getLogger(CustomerStatusService.class);

    private final CustomerStatusRepository repository;
    private final BankingProperties properties;
    private final Clock clock;

    public CustomerStatusService(CustomerStatusRepository repository, BankingProperties properties, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<String> localStatus(Long customerUserId) {
        if (customerUserId == null) {
            return Optional.empty();
        }
        return repository.findById(customerUserId).map(CustomerStatusRecord::getStatus);
    }

    public void assertNotBlocked(Long customerUserId) {
        Optional<String> status = localStatus(customerUserId);
        if (status.isPresent() && properties.isBlockedStatus(status.get())) {
            throw BankingException.forbidden("CUSTOMER_BLOCKED", "Customer is not permitted to transact");
        }
    }

    /** Caller-side check: a blocked customer cannot initiate money movement, regardless of target account. */
    public void assertCallerMayTransact(AuthenticatedUser caller) {
        if (caller.customerStatus() != null && properties.isBlockedStatus(caller.customerStatus())) {
            throw BankingException.forbidden("CUSTOMER_BLOCKED", "Customer is not permitted to transact");
        }
        assertNotBlocked(caller.userId());
    }

    /**
     * Customers opening their own account must carry an ACTIVE/KYC-verified {@code customerStatus} claim when the
     * claim is present; employees opening on behalf of a customer rely on the local projection only.
     */
    public void assertMayOpenAccount(AuthenticatedUser caller, Long targetCustomerId) {
        boolean self = targetCustomerId.equals(caller.userId());
        if (self && caller.customerStatus() != null && !properties.isOpeningAllowedStatus(caller.customerStatus())) {
            if (properties.isBlockedStatus(caller.customerStatus())) {
                throw BankingException.forbidden("CUSTOMER_BLOCKED", "Customer is not permitted to open accounts");
            }
            throw BankingException.forbidden("KYC_REQUIRED", "Customer must be ACTIVE and KYC verified to open an account");
        }
        assertNotBlocked(targetCustomerId);
    }

    /** Upserts the projection; returns false when the event is older than the stored state. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean apply(Long customerUserId, String status, String eventId, Instant occurredAt) {
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Instant eventTime = (occurredAt == null ? now : occurredAt).truncatedTo(ChronoUnit.MILLIS);
        Optional<CustomerStatusRecord> existing = repository.lockById(customerUserId);
        if (existing.isPresent()) {
            boolean applied = existing.get().apply(normalized, eventId, eventTime, now);
            if (!applied) {
                log.info("Ignored stale customer status event eventId={}", eventId);
            }
            return applied;
        }
        repository.save(new CustomerStatusRecord(customerUserId, normalized, eventId, eventTime, now));
        return true;
    }
}
