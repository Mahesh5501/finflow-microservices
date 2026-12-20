package com.finflow.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.commerce.catalogue.application.CatalogueService;
import com.finflow.commerce.catalogue.dto.ProductRequest;
import com.finflow.commerce.catalogue.dto.ProductResponse;
import com.finflow.commerce.integration.event.DomainEventOutbox;
import com.finflow.commerce.integration.event.DomainEventOutboxRepository;
import com.finflow.commerce.integration.event.DomainEventOutboxStatus;
import com.finflow.commerce.order.application.CommerceService;
import com.finflow.commerce.order.domain.OrderStatus;
import com.finflow.commerce.order.dto.CreateOrderRequest;
import com.finflow.commerce.order.dto.OrderItemRequest;
import com.finflow.commerce.order.dto.OrderResponse;
import com.finflow.commerce.payment.PaymentOutcome;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs against real MySQL + Kafka: Flyway applies V1 and Hibernate validates every entity against it,
 * then an order placement must leave blueprint envelopes in the outbox and deliver them to commerce.events.
 * Skipped automatically when Docker is unavailable.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class CommercePersistenceIT {

    private static final long SELLER = 501L;
    private static final long BUYER = 900L;

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("commerce")
            .withUsername("commerce_svc")
            .withPassword("commerce");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.1");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("commerce.events.kafka-enabled", () -> "true");
        registry.add("commerce.events.outbox-poll-ms", () -> "200");
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired private Flyway flyway;
    @Autowired private CatalogueService catalogue;
    @Autowired private CommerceService orders;
    @Autowired private DomainEventOutboxRepository domainEvents;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void flywayBaselineAppliedAndHibernateValidatesSchema() {
        assertNotNull(flyway.info().current(), "V1 baseline must be applied");
        assertEquals("3", flyway.info().current().getVersion().getVersion());
    }

    @Test
    void orderPlacementWritesEnvelopeToOutboxAndPublishesToKafka() throws Exception {
        ProductResponse product = catalogue.createProduct(List.of(SELLER),
                new ProductRequest("IT Product " + UUID.randomUUID(), new BigDecimal("125.50"), 5, null));
        OrderResponse order = orders.createOrder(BUYER, List.of(), UUID.randomUUID().toString(), null,
                new CreateOrderRequest(SELLER, List.of(new OrderItemRequest(product.productId(), 2)),
                        null, null, PaymentOutcome.APPROVED));
        String aggregateKey = String.valueOf(order.orderId());

        List<DomainEventOutbox> rows = domainEvents.findByAggregateKeyOrderByIdAsc(aggregateKey);
        assertEquals("commerce.order.placed", rows.getFirst().getEventType());
        if (order.status() == OrderStatus.CONFIRMED) {
            assertTrue(rows.stream().anyMatch(r -> r.getEventType().equals("commerce.order.paid")));
        }

        JsonNode placed = objectMapper.readTree(rows.getFirst().getPayload());
        assertEquals("commerce.order.placed", placed.get("eventType").asText());
        assertEquals("commerce-service", placed.get("source").asText());
        assertEquals(1, placed.get("version").asInt());
        assertEquals("ORDER", placed.get("aggregateType").asText());
        assertEquals(aggregateKey, placed.get("aggregateId").asText());
        assertEquals(BUYER, placed.get("customerUserId").asLong());
        assertTrue(placed.hasNonNull("correlationId"));
        assertEquals(0, new BigDecimal("251.0000").compareTo(placed.get("payload").get("amount").decimalValue()));

        await().atMost(Duration.ofSeconds(30)).until(() ->
                domainEvents.findByAggregateKeyOrderByIdAsc(aggregateKey).stream()
                        .allMatch(r -> r.getStatus() == DomainEventOutboxStatus.PUBLISHED));

        List<String> delivered = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "commerce-it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of("commerce.events"));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (aggregateKey.equals(record.key())) {
                        delivered.add(objectMapper.readTree(record.value()).get("eventType").asText());
                    }
                }
                return delivered.contains("commerce.order.placed");
            });
        }
        assertEquals("commerce.order.placed", delivered.getFirst());
    }
}
