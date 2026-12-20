package com.finflow.credit.banking;

import com.finflow.credit.common.Times;
import com.finflow.credit.messaging.EventEnvelope;
import com.finflow.credit.messaging.InboxGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Consumes core-banking saga replies. Exactly-once effect is guaranteed twice over: the inbox (processed_events by
 * eventId) and the bank_request state machine (only PENDING requests transition), both inside one transaction.
 */
@Service
public class BankingReplyHandler {

    private static final Logger log = LoggerFactory.getLogger(BankingReplyHandler.class);
    static final String CONSUMER = "lending-banking-events";

    public static final String DEBIT_COMPLETED = "banking.credit-debit.completed";
    public static final String DEBIT_FAILED = "banking.credit-debit.failed";
    public static final String DISBURSEMENT_COMPLETED = "banking.credit-disbursement.completed";
    public static final String DISBURSEMENT_FAILED = "banking.credit-disbursement.failed";
    static final Set<String> HANDLED = Set.of(DEBIT_COMPLETED, DEBIT_FAILED, DISBURSEMENT_COMPLETED, DISBURSEMENT_FAILED);

    private final BankRequestRepository requests;
    private final InboxGuard inboxGuard;
    private final Map<BankRequest.ReferenceType, BankReplyParticipant> participants =
            new EnumMap<>(BankRequest.ReferenceType.class);
    private final Clock clock;

    public BankingReplyHandler(BankRequestRepository requests, InboxGuard inboxGuard,
                               List<BankReplyParticipant> participants, Clock clock) {
        this.requests = requests;
        this.inboxGuard = inboxGuard;
        this.clock = clock;
        participants.forEach(p -> this.participants.put(p.referenceType(), p));
    }

    public static boolean handles(String eventType) {
        return HANDLED.contains(eventType);
    }

    @Transactional
    public void handle(EventEnvelope event) {
        if (!handles(event.eventType())) {
            return;
        }
        if (!inboxGuard.firstDelivery(event.eventId(), CONSUMER, event.eventType())) {
            log.info("Duplicate banking reply eventId={} skipped", event.eventId());
            return;
        }
        String requestId = event.payloadText("requestId");
        if (requestId == null) {
            log.warn("Banking reply {} without requestId ignored", event.eventId());
            return;
        }
        BankRequest request = requests.findByRequestIdForUpdate(requestId).orElse(null);
        if (request == null) {
            log.warn("Banking reply {} for unknown requestId={} ignored", event.eventId(), requestId);
            return;
        }
        boolean disbursementReply = event.eventType().startsWith("banking.credit-disbursement.");
        if (disbursementReply != (request.getCommandType() == BankRequest.CommandType.CREDIT_DISBURSEMENT)) {
            log.warn("Banking reply type {} does not match request {} command {}", event.eventType(), requestId,
                    request.getCommandType());
            return;
        }
        if (request.getStatus() != BankRequest.Status.PENDING) {
            log.info("Bank request {} already {}, reply {} ignored", requestId, request.getStatus(), event.eventId());
            return;
        }
        BigDecimal replied = event.payloadDecimal("amount");
        if (replied != null && replied.compareTo(request.getAmount()) != 0) {
            log.warn("Banking reply amount mismatch for request {}; using requested amount", requestId);
        }
        boolean success = event.eventType().endsWith(".completed");
        String reason = success ? null : event.payloadText("reason");
        if (success) {
            request.complete(Times.now(clock));
        } else {
            request.fail(reason, Times.now(clock));
        }
        BankReplyParticipant participant = participants.get(request.getReferenceType());
        if (participant == null) {
            throw new IllegalStateException("No participant for " + request.getReferenceType());
        }
        participant.onBankReply(request, success, reason);
        log.info("Bank request {} {} ({})", requestId, request.getStatus(), request.getReferenceType());
    }
}
