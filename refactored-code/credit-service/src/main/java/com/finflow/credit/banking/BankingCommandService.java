package com.finflow.credit.banking;

import com.finflow.credit.common.Times;
import com.finflow.credit.config.Topics;
import com.finflow.credit.messaging.OutboxService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Saga step initiator: records a {@link BankRequest} and writes the command to the outbox in the caller's
 * transaction. Commands are keyed by core-banking account id so core-banking processes one account in order.
 */
@Service
public class BankingCommandService {

    public static final String DEBIT_REQUESTED = "banking.credit-debit.requested";
    public static final String DISBURSEMENT_REQUESTED = "banking.credit-disbursement.requested";

    private final BankRequestRepository repository;
    private final OutboxService outbox;
    private final Clock clock;

    public BankingCommandService(BankRequestRepository repository, OutboxService outbox, Clock clock) {
        this.repository = repository;
        this.outbox = outbox;
        this.clock = clock;
    }

    /** Debit the customer's core-banking account (card payment or loan repayment). */
    @Transactional(propagation = Propagation.MANDATORY)
    public BankRequest requestDebit(BankRequest.ReferenceType referenceType, Long referenceId, String accountId,
                                    Long customerUserId, BigDecimal amount, String currency) {
        Instant now = Times.now(clock);
        BankRequest request = repository.save(new BankRequest(UUID.randomUUID().toString(),
                BankRequest.CommandType.CREDIT_DEBIT, referenceType, referenceId, accountId, customerUserId, amount,
                currency, now));
        publish(request);
        return request;
    }

    /** Credit the customer's account with an approved loan principal. */
    @Transactional(propagation = Propagation.MANDATORY)
    public BankRequest requestDisbursement(Long loanId, String accountId, Long customerUserId, BigDecimal amount,
                                           String currency) {
        Instant now = Times.now(clock);
        BankRequest request = repository.save(new BankRequest(UUID.randomUUID().toString(),
                BankRequest.CommandType.CREDIT_DISBURSEMENT, BankRequest.ReferenceType.LOAN_DISBURSEMENT, loanId,
                accountId, customerUserId, amount, currency, now));
        publish(request);
        return request;
    }

    /** (Re)publishes the command with the same requestId; core-banking is idempotent on requestId. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(BankRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestId", request.getRequestId());
        String eventType;
        if (request.getCommandType() == BankRequest.CommandType.CREDIT_DISBURSEMENT) {
            eventType = DISBURSEMENT_REQUESTED;
            payload.put("loanId", request.getReferenceId());
        } else {
            eventType = DEBIT_REQUESTED;
            payload.put("referenceType", request.getReferenceType().name());
            payload.put("referenceId", String.valueOf(request.getReferenceId()));
        }
        payload.put("accountId", request.getAccountId());
        payload.put("customerUserId", request.getCustomerUserId());
        payload.put("amount", request.getAmount());
        payload.put("currency", request.getCurrency());
        String aggregateType = request.getReferenceType() == BankRequest.ReferenceType.CARD_PAYMENT ? "CARD_PAYMENT" : "LOAN";
        outbox.enqueue(Topics.BANKING_COMMANDS, request.getAccountId(), eventType, aggregateType,
                String.valueOf(request.getReferenceId()), request.getCustomerUserId(), payload);
        request.markPublished(Times.now(clock));
    }
}
