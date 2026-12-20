package com.finflow.credit.customer;

import com.finflow.credit.common.Times;
import com.finflow.credit.messaging.EventEnvelope;
import com.finflow.credit.messaging.InboxGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

@Service
public class IdentityEventHandler {

    private static final Logger log = LoggerFactory.getLogger(IdentityEventHandler.class);
    static final String CONSUMER = "lending-identity-events";
    static final Set<String> HANDLED = Set.of(
            "identity.customer.registered",
            "identity.kyc.submitted",
            "identity.kyc.approved",
            "identity.kyc.rejected",
            "identity.customer.status-changed");

    private final CustomerStatusRepository repository;
    private final InboxGuard inboxGuard;
    private final Clock clock;

    public IdentityEventHandler(CustomerStatusRepository repository, InboxGuard inboxGuard, Clock clock) {
        this.repository = repository;
        this.inboxGuard = inboxGuard;
        this.clock = clock;
    }

    @Transactional
    public void handle(EventEnvelope event) {
        if (!HANDLED.contains(event.eventType())) {
            return;
        }
        if (!inboxGuard.firstDelivery(event.eventId(), CONSUMER, event.eventType())) {
            log.debug("Skipping duplicate identity event {}", event.eventId());
            return;
        }
        Long userId = event.payloadLong("userId");
        if (userId == null) {
            userId = event.customerUserId();
        }
        if (userId == null) {
            log.warn("Identity event {} type={} without userId ignored", event.eventId(), event.eventType());
            return;
        }
        Instant now = Times.now(clock);
        Long customerId = userId;
        CustomerStatus customer = repository.findById(customerId)
                .orElseGet(() -> new CustomerStatus(customerId, "ACTIVE", CustomerStatus.KYC_NONE, now));
        switch (event.eventType()) {
            case "identity.customer.registered" -> customer.updateStatus("ACTIVE", now);
            case "identity.kyc.submitted" -> customer.updateKyc(CustomerStatus.KYC_SUBMITTED, now);
            case "identity.kyc.approved" -> customer.updateKyc(CustomerStatus.KYC_APPROVED, now);
            case "identity.kyc.rejected" -> customer.updateKyc(CustomerStatus.KYC_REJECTED, now);
            case "identity.customer.status-changed" -> {
                String status = event.payloadText("status");
                if (status != null && !status.isBlank()) {
                    customer.updateStatus(status.trim().toUpperCase(Locale.ROOT), now);
                }
            }
            default -> {
                return;
            }
        }
        repository.save(customer);
        log.info("Customer projection updated userId={} type={}", userId, event.eventType());
    }
}
