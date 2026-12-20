package com.finflow.banking.saga;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.finflow.banking.account.application.AccountNumberGenerator;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.persistence.AccountRepository;
import com.finflow.banking.audit.AuditService;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.common.Money;
import com.finflow.banking.ledger.application.FundsCheck;
import com.finflow.banking.ledger.application.GlAccounts;
import com.finflow.banking.ledger.application.GlCode;
import com.finflow.banking.ledger.application.JournalRequest;
import com.finflow.banking.ledger.application.LedgerService;
import com.finflow.banking.ledger.application.LimitCategory;
import com.finflow.banking.ledger.application.PostingInstruction;
import com.finflow.banking.ledger.domain.Channel;
import com.finflow.banking.ledger.domain.JournalEntry;
import com.finflow.banking.messaging.MalformedEventException;
import com.finflow.banking.messaging.inbox.InboxService;
import com.finflow.banking.messaging.outbox.OutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Handles banking.commands (wallet load/unload, credit disbursement/debit) exactly once per business request:
 * <ul>
 *   <li>processed_events (eventId) skips redelivery of the same message;</li>
 *   <li>saga_requests (type, sagaId/requestId) makes re-published commands re-emit the stored reply;</li>
 *   <li>the posting, both dedupe rows and the reply outbox row commit in one transaction.</li>
 * </ul>
 * Business failures (insufficient funds, not owner, frozen...) roll back and are recorded in a second transaction
 * as a FAILED saga with a {@code *.failed} reply.
 */
@Service
public class BankingCommandHandler {

    public static final String CONSUMER = "account.banking-commands";
    private static final Logger log = LoggerFactory.getLogger(BankingCommandHandler.class);
    private static final String SAGA_AGGREGATE = "SAGA";

    private final ObjectMapper objectMapper;
    private final ObjectReader decimalReader;
    private final InboxService inbox;
    private final SagaRequestRepository sagaRequests;
    private final AccountRepository accounts;
    private final LedgerService ledger;
    private final GlAccounts glAccounts;
    private final OutboxService outbox;
    private final AuditService audit;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public BankingCommandHandler(ObjectMapper objectMapper, InboxService inbox, SagaRequestRepository sagaRequests,
                                 AccountRepository accounts, LedgerService ledger, GlAccounts glAccounts,
                                 OutboxService outbox, AuditService audit, TransactionTemplate transactionTemplate,
                                 Clock clock) {
        this.objectMapper = objectMapper;
        this.decimalReader = objectMapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        this.inbox = inbox;
        this.sagaRequests = sagaRequests;
        this.accounts = accounts;
        this.ledger = ledger;
        this.glAccounts = glAccounts;
        this.outbox = outbox;
        this.audit = audit;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    /** Parsed command. Fields not used by a type are null. */
    record SagaCommand(SagaType type, String eventId, String requestId, String accountRef, Long customerUserId,
                       String rawAmount, String currency, String walletId, String loanId, String referenceType,
                       String referenceId) {
    }

    public void handle(String rawMessage) {
        JsonNode envelope;
        try {
            envelope = decimalReader.readTree(rawMessage);
        } catch (JsonProcessingException ex) {
            throw new MalformedEventException("banking.commands message is not valid JSON", ex);
        }
        String eventType = text(envelope, "eventType");
        Optional<SagaType> type = SagaType.fromRequestedType(eventType);
        if (type.isEmpty()) {
            log.debug("Ignoring unsupported banking command type={}", eventType);
            return;
        }
        String eventId = text(envelope, "eventId");
        if (eventId == null || eventId.length() > 64) {
            throw new MalformedEventException("banking command without a valid eventId");
        }
        if (inbox.isProcessed(eventId)) {
            log.info("Duplicate banking command skipped eventId={} type={}", eventId, eventType);
            return;
        }
        SagaCommand command = parse(type.get(), eventId, envelope.path("payload"));
        try {
            transactionTemplate.executeWithoutResult(status -> {
                if (!inbox.markProcessed(eventId, CONSUMER) || replayExisting(command)) {
                    return;
                }
                complete(command);
            });
        } catch (BankingException ex) {
            log.info("Banking command rejected type={} requestId={} code={}", command.type(), command.requestId(),
                    ex.code());
            transactionTemplate.executeWithoutResult(status -> {
                if (!inbox.markProcessed(eventId, CONSUMER) || replayExisting(command)) {
                    return;
                }
                fail(command, ex.code());
            });
        }
    }

    private SagaCommand parse(SagaType type, String eventId, JsonNode payload) {
        String requestId = text(payload, type.idField());
        if (requestId == null || requestId.isBlank() || requestId.length() > 64) {
            throw new MalformedEventException("banking command without a valid " + type.idField());
        }
        Long customerUserId = payload.hasNonNull("customerUserId") && payload.get("customerUserId").canConvertToLong()
                ? payload.get("customerUserId").asLong() : null;
        return new SagaCommand(type, eventId, requestId, text(payload, "accountId"), customerUserId,
                text(payload, "amount"), text(payload, "currency"), text(payload, "walletId"),
                text(payload, "loanId"), text(payload, "referenceType"), text(payload, "referenceId"));
    }

    private boolean replayExisting(SagaCommand command) {
        Optional<SagaRequest> existing = sagaRequests.findByRequestTypeAndRequestId(command.type(), command.requestId());
        if (existing.isEmpty()) {
            return false;
        }
        SagaRequest saga = existing.get();
        try {
            outbox.enqueue(saga.getReplyEventType(), SAGA_AGGREGATE, saga.getRequestId(), saga.getCustomerUserId(),
                    decimalReader.readTree(saga.getReplyPayload()));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Stored saga reply is unreadable", ex);
        }
        log.info("Re-published stored reply type={} requestId={} status={}", command.type(), command.requestId(),
                saga.getStatus());
        return true;
    }

    private void complete(SagaCommand command) {
        BigDecimal amount = parseAmount(command.rawAmount());
        Account account = resolveAccount(command.accountRef());
        if (command.customerUserId() != null && !account.isOwnedBy(command.customerUserId())) {
            throw BankingException.forbidden("NOT_ACCOUNT_OWNER", "Account does not belong to the customer");
        }
        String currency = command.currency() == null ? account.getCurrency() : command.currency();
        if (!currency.equals(account.getCurrency())) {
            throw BankingException.unprocessable("CURRENCY_MISMATCH", "Account currency does not match");
        }
        List<PostingInstruction> postings = postings(command, account.getId(), amount);
        JournalEntry journal = ledger.post(JournalRequest.of(command.type().journalType(), command.requestId(),
                narrative(command), Channel.SAGA, currency, null, "saga:" + command.type().name().toLowerCase(),
                postings));

        Map<String, Object> reply = basePayload(command, amount);
        reply.put("transactionId", journal.getId());
        save(command, SagaRequest.Status.COMPLETED, account.getCustomerUserId(), amount, currency, journal.getId(),
                null, command.type().completedType(), reply);
        audit.success("saga:" + command.type().name(), command.type().name(), "SAGA", command.requestId(),
                "transactionId=" + journal.getId());
    }

    private void fail(SagaCommand command, String reason) {
        BigDecimal amount = tryParseAmount(command.rawAmount());
        Long customerUserId = command.customerUserId();
        if (customerUserId == null) {
            customerUserId = findAccount(command.accountRef()).map(Account::getCustomerUserId).orElse(null);
        }
        Map<String, Object> reply = basePayload(command, amount);
        reply.put("reason", reason);
        save(command, SagaRequest.Status.FAILED, customerUserId, amount, command.currency(), null, reason,
                command.type().failedType(), reply);
        audit.failure("saga:" + command.type().name(), command.type().name(), "SAGA", command.requestId(),
                "code=" + reason);
    }

    private void save(SagaCommand command, SagaRequest.Status status, Long customerUserId, BigDecimal amount,
                      String currency, String journalId, String failureReason, String replyType,
                      Map<String, Object> reply) {
        String replyJson;
        try {
            replyJson = objectMapper.writeValueAsString(reply);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize saga reply", ex);
        }
        String accountRef = command.accountRef() == null ? null
                : command.accountRef().substring(0, Math.min(32, command.accountRef().length()));
        String safeCurrency = currency != null && currency.matches("^[A-Z]{3}$") ? currency : null;
        sagaRequests.save(new SagaRequest(command.type(), command.requestId(), status, accountRef, customerUserId,
                amount, safeCurrency, journalId, failureReason, replyType, replyJson, command.eventId(),
                clock.instant().truncatedTo(ChronoUnit.MILLIS)));
        outbox.enqueue(replyType, SAGA_AGGREGATE, command.requestId(), customerUserId, reply);
    }

    private List<PostingInstruction> postings(SagaCommand command, Long accountId, BigDecimal amount) {
        return switch (command.type()) {
            case WALLET_LOAD -> List.of(
                    PostingInstruction.debit(accountId, amount, FundsCheck.STANDARD, LimitCategory.TRANSFER),
                    PostingInstruction.credit(glAccounts.id(GlCode.WALLET_SETTLEMENT), amount));
            case WALLET_UNLOAD -> List.of(
                    PostingInstruction.debit(glAccounts.id(GlCode.WALLET_SETTLEMENT), amount),
                    PostingInstruction.credit(accountId, amount));
            case CREDIT_DISBURSEMENT -> List.of(
                    PostingInstruction.debit(glAccounts.id(GlCode.LOAN_DISBURSEMENT), amount),
                    PostingInstruction.credit(accountId, amount));
            case CREDIT_DEBIT -> {
                GlCode target = switch (command.referenceType() == null ? "" : command.referenceType()) {
                    case "CARD_PAYMENT" -> GlCode.CARD_SETTLEMENT;
                    case "LOAN_REPAYMENT" -> GlCode.LOAN_REPAYMENT;
                    default -> throw BankingException.badRequest("INVALID_REFERENCE_TYPE",
                            "referenceType must be CARD_PAYMENT or LOAN_REPAYMENT");
                };
                yield List.of(
                        PostingInstruction.debit(accountId, amount, FundsCheck.STANDARD, LimitCategory.NONE),
                        PostingInstruction.credit(glAccounts.id(target), amount));
            }
        };
    }

    private static String narrative(SagaCommand command) {
        return switch (command.type()) {
            case WALLET_LOAD -> "Transfer to FinFlow wallet";
            case WALLET_UNLOAD -> "Transfer from FinFlow wallet";
            case CREDIT_DISBURSEMENT -> "Loan disbursement";
            case CREDIT_DEBIT -> "CARD_PAYMENT".equals(command.referenceType()) ? "Credit card payment" : "Loan repayment";
        };
    }

    private static Map<String, Object> basePayload(SagaCommand command, BigDecimal amount) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(command.type().idField(), command.requestId());
        switch (command.type()) {
            case WALLET_LOAD, WALLET_UNLOAD -> payload.put("walletId", command.walletId());
            case CREDIT_DISBURSEMENT -> payload.put("loanId", command.loanId());
            case CREDIT_DEBIT -> {
                payload.put("referenceType", command.referenceType());
                payload.put("referenceId", command.referenceId());
            }
        }
        payload.put("accountId", command.accountRef());
        payload.put("amount", amount);
        return payload;
    }

    private Account resolveAccount(String accountRef) {
        Account account = findAccount(accountRef)
                .orElseThrow(() -> BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found"));
        if (!account.isCustomerAccount()) {
            throw BankingException.notFound("ACCOUNT_NOT_FOUND", "Account not found");
        }
        return account;
    }

    /** accountId may carry the 12-digit account number or the numeric internal id. */
    private Optional<Account> findAccount(String accountRef) {
        if (accountRef == null || accountRef.isBlank()) {
            return Optional.empty();
        }
        String ref = accountRef.trim();
        if (AccountNumberGenerator.isValid(ref)) {
            Optional<Account> byNumber = accounts.findByAccountNumber(ref);
            if (byNumber.isPresent()) {
                return byNumber;
            }
        }
        if (ref.matches("^[0-9]{1,18}$")) {
            return accounts.findById(Long.valueOf(ref));
        }
        return Optional.empty();
    }

    private static BigDecimal parseAmount(String raw) {
        BigDecimal amount = tryParseAmount(raw);
        if (amount == null) {
            throw BankingException.badRequest("INVALID_AMOUNT", "amount is missing or invalid");
        }
        return Money.positive(amount, "amount");
    }

    private static BigDecimal tryParseAmount(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(raw.trim());
            return value.signum() > 0 && value.stripTrailingZeros().scale() <= Money.SCALE ? Money.of(value) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
