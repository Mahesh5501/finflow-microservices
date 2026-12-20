package com.finflow.banking.customer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.banking.messaging.EventTypes;
import com.finflow.banking.messaging.KafkaMdc;
import com.finflow.banking.messaging.MalformedEventException;
import com.finflow.banking.messaging.inbox.InboxService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/** Projects {@code identity.customer.status-changed} into customer_status; other identity events are ignored. */
@Component
public class IdentityEventsConsumer {

    public static final String CONSUMER = "account.identity-events";
    private static final Logger log = LoggerFactory.getLogger(IdentityEventsConsumer.class);

    private final ObjectMapper objectMapper;
    private final InboxService inbox;
    private final CustomerStatusService customerStatus;
    private final TransactionTemplate transactionTemplate;

    public IdentityEventsConsumer(ObjectMapper objectMapper, InboxService inbox, CustomerStatusService customerStatus,
                                  TransactionTemplate transactionTemplate) {
        this.objectMapper = objectMapper;
        this.inbox = inbox;
        this.customerStatus = customerStatus;
        this.transactionTemplate = transactionTemplate;
    }

    @KafkaListener(id = "account-identity-events",
            topics = "${finflow.kafka.topics.identity-events:identity.events}",
            groupId = "${spring.kafka.consumer.group-id:banking-service}",
            autoStartup = "${finflow.kafka.listeners-enabled:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        KafkaMdc.bind(record);
        try {
            handle(record.value());
        } finally {
            KafkaMdc.clear();
        }
    }

    public void handle(String raw) {
        JsonNode envelope;
        try {
            envelope = objectMapper.readTree(raw);
        } catch (JsonProcessingException ex) {
            throw new MalformedEventException("identity.events message is not valid JSON", ex);
        }
        if (!EventTypes.IDENTITY_CUSTOMER_STATUS_CHANGED.equals(envelope.path("eventType").asText())) {
            return;
        }
        String eventId = envelope.path("eventId").asText(null);
        JsonNode payload = envelope.path("payload");
        if (eventId == null || eventId.length() > 64 || !payload.path("userId").canConvertToLong()
                || payload.path("status").asText("").isBlank()) {
            throw new MalformedEventException("customer status event missing eventId, userId or status");
        }
        long userId = payload.path("userId").asLong();
        String status = payload.path("status").asText();
        Instant occurredAt = parseInstant(envelope.path("occurredAt").asText(null));
        transactionTemplate.executeWithoutResult(tx -> {
            if (!inbox.markProcessed(eventId, CONSUMER)) {
                log.info("Duplicate identity event skipped eventId={}", eventId);
                return;
            }
            boolean applied = customerStatus.apply(userId, status, eventId, occurredAt);
            log.info("Customer status projection userId={} status={} applied={}", userId, status, applied);
        });
    }

    private static Instant parseInstant(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }
}
