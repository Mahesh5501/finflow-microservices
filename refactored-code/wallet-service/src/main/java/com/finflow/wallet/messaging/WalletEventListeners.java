package com.finflow.wallet.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.wallet.common.CorrelationId;
import com.finflow.wallet.outbox.EventTypes;
import com.finflow.wallet.saga.BankSagaService;
import com.finflow.wallet.saga.BankingReply;
import com.finflow.wallet.wallet.application.CustomerStatusService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Consumes {@code banking.events} (saga replies) and {@code identity.events} (customer status).
 * Unknown event types are ignored (forward compatible); malformed envelopes go to the DLT without retries.
 */
@Component
public class WalletEventListeners {

    private static final Logger log = LoggerFactory.getLogger(WalletEventListeners.class);

    private static final Set<String> SAGA_REPLIES = Set.of(
            EventTypes.BANKING_WALLET_LOAD_COMPLETED,
            EventTypes.BANKING_WALLET_LOAD_FAILED,
            EventTypes.BANKING_WALLET_UNLOAD_COMPLETED,
            EventTypes.BANKING_WALLET_UNLOAD_FAILED
    );

    private final ObjectMapper objectMapper;
    private final BankSagaService sagaService;
    private final CustomerStatusService customerStatusService;

    public WalletEventListeners(
            ObjectMapper objectMapper,
            BankSagaService sagaService,
            CustomerStatusService customerStatusService
    ) {
        this.objectMapper = objectMapper;
        this.sagaService = sagaService;
        this.customerStatusService = customerStatusService;
    }

    @KafkaListener(
            id = "wallet-banking-replies",
            idIsGroup = false,
            topics = "${wallet.kafka.topics.banking-events}",
            autoStartup = "${wallet.kafka.listeners-enabled:true}"
    )
    public void onBankingEvent(ConsumerRecord<String, String> record) {
        JsonNode envelope = parse(record);
        String eventType = envelope.path("eventType").asText("");
        if (!SAGA_REPLIES.contains(eventType)) {
            return;
        }
        withCorrelation(envelope, () -> {
            JsonNode payload = envelope.path("payload");
            String sagaId = text(payload, "sagaId");
            if (sagaId == null) {
                throw new MalformedEventException("Saga reply without sagaId eventId=" + envelope.path("eventId").asText());
            }
            sagaService.handleReply(new BankingReply(
                    requireEventId(envelope),
                    eventType,
                    sagaId,
                    payload.hasNonNull("walletId") ? payload.get("walletId").asLong() : null,
                    text(payload, "accountId"),
                    payload.hasNonNull("amount") ? new BigDecimal(payload.get("amount").asText()) : null,
                    text(payload, "reason")
            ));
        });
    }

    @KafkaListener(
            id = "wallet-identity-status",
            idIsGroup = false,
            topics = "${wallet.kafka.topics.identity-events}",
            autoStartup = "${wallet.kafka.listeners-enabled:true}"
    )
    public void onIdentityEvent(ConsumerRecord<String, String> record) {
        JsonNode envelope = parse(record);
        if (!EventTypes.IDENTITY_CUSTOMER_STATUS_CHANGED.equals(envelope.path("eventType").asText(""))) {
            return;
        }
        withCorrelation(envelope, () -> {
            JsonNode payload = envelope.path("payload");
            Long userId = payload.hasNonNull("userId") ? payload.get("userId").asLong() : null;
            customerStatusService.onStatusChanged(requireEventId(envelope), userId, text(payload, "status"));
        });
    }

    private JsonNode parse(ConsumerRecord<String, String> record) {
        if (record.value() == null) {
            throw new MalformedEventException("Empty record topic=" + record.topic() + " offset=" + record.offset());
        }
        try {
            return objectMapper.readTree(record.value());
        } catch (JsonProcessingException ex) {
            throw new MalformedEventException("Invalid JSON topic=" + record.topic() + " offset=" + record.offset(), ex);
        }
    }

    private static String requireEventId(JsonNode envelope) {
        String eventId = text(envelope, "eventId");
        if (eventId == null || eventId.length() > 64) {
            throw new MalformedEventException("Envelope eventId missing or too long");
        }
        return eventId;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static void withCorrelation(JsonNode envelope, Runnable action) {
        CorrelationId.set(CorrelationId.sanitizeOrGenerate(text(envelope, "correlationId")));
        try {
            action.run();
        } finally {
            CorrelationId.clear();
        }
        log.debug("Processed eventId={} type={}", text(envelope, "eventId"), text(envelope, "eventType"));
    }
}
