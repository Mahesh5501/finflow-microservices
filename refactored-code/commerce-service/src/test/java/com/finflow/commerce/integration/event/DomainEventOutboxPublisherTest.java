package com.finflow.commerce.integration.event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class DomainEventOutboxPublisherTest {

    @Autowired
    private CommerceEventPublisher eventPublisher;

    @Autowired
    private DomainEventOutboxRepository outboxRepository;

    @Autowired
    private DomainEventOutboxRelay relay;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void publish_writesPendingRow_andRelayMarksPublished() throws Exception {
        long orderId = 77001L;
        transactionTemplate.executeWithoutResult(status ->
                eventPublisher.publish(new CommerceDomainEvent(
                        CommerceEventType.ORDER_PAID,
                        orderId,
                        "ORD-OUTBOX",
                        10L,
                        1L,
                        new BigDecimal("10.00"),
                        "INR",
                        Instant.now()
                ))
        );

        List<DomainEventOutbox> pending =
                outboxRepository.findTop50ByStatusOrderByCreatedAtAsc(DomainEventOutboxStatus.PENDING);
        DomainEventOutbox row = pending.stream()
                .filter(r -> r.getAggregateKey().equals(String.valueOf(orderId)))
                .findFirst().orElseThrow();
        assertEquals("commerce.order.paid", row.getEventType());

        JsonNode envelope = objectMapper.readTree(row.getPayload());
        for (String field : List.of("eventId", "eventType", "version", "occurredAt", "source", "correlationId",
                "aggregateType", "aggregateId", "customerUserId", "payload")) {
            assertTrue(envelope.has(field), "envelope field " + field);
        }
        assertEquals(row.getEventId(), envelope.get("eventId").asText());
        assertEquals("commerce.order.paid", envelope.get("eventType").asText());
        assertEquals(1, envelope.get("version").asInt());
        assertEquals("commerce-service", envelope.get("source").asText());
        assertEquals("ORDER", envelope.get("aggregateType").asText());
        assertEquals(String.valueOf(orderId), envelope.get("aggregateId").asText());
        assertEquals(1L, envelope.get("customerUserId").asLong());
        assertEquals("ORD-OUTBOX", envelope.get("payload").get("orderNumber").asText());

        relay.drain();

        List<DomainEventOutbox> stillPending =
                outboxRepository.findTop50ByStatusOrderByCreatedAtAsc(DomainEventOutboxStatus.PENDING);
        assertEquals(0, stillPending.stream().filter(r -> r.getAggregateKey().equals(String.valueOf(orderId))).count());
    }
}
