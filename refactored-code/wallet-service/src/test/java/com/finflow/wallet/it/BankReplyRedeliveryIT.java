package com.finflow.wallet.it;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.wallet.ledger.PostingRepository;
import com.finflow.wallet.outbox.EventTypes;
import com.finflow.wallet.outbox.OutboxRepository;
import com.finflow.wallet.saga.BankSagaService;
import com.finflow.wallet.saga.BankTransferSagaRepository;
import com.finflow.wallet.saga.SagaStatus;
import com.finflow.wallet.saga.dto.BankTransferRequest;
import com.finflow.wallet.saga.dto.SagaResponse;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.support.TestUsers;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.dto.WalletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * End-to-end over Kafka: a {@code banking.wallet-load.completed} reply delivered twice (same eventId) and once more
 * as a re-published copy (new eventId) credits the wallet exactly once.
 */
@Testcontainers(disabledWithoutDocker = true)
class BankReplyRedeliveryIT extends AbstractContainersIT {

    @Autowired
    private WalletService walletService;
    @Autowired
    private BankSagaService sagaService;
    @Autowired
    private BankTransferSagaRepository sagaRepository;
    @Autowired
    private PostingRepository postingRepository;
    @Autowired
    private OutboxRepository outboxRepository;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void redeliveredLoadCompletedCreditsOnce() throws Exception {
        AuthenticatedUser user = TestUsers.customer(900_000L + ThreadLocalRandom.current().nextLong(1_000_000L));
        WalletResponse wallet = walletService.createWallet(user, "INR");
        SagaResponse saga = sagaService.requestLoad(wallet.walletId(), user,
                new BankTransferRequest("ACC-77889900", new BigDecimal("250.00")));

        String eventId = UUID.randomUUID().toString();
        String reply = envelope(eventId, saga, wallet.walletId());
        kafkaTemplate.send("banking.events", saga.sagaId(), reply).get(10, TimeUnit.SECONDS);
        kafkaTemplate.send("banking.events", saga.sagaId(), reply).get(10, TimeUnit.SECONDS);
        kafkaTemplate.send("banking.events", saga.sagaId(), envelope(UUID.randomUUID().toString(), saga, wallet.walletId()))
                .get(10, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() ->
                assertEquals(SagaStatus.COMPLETED, sagaRepository.findById(saga.sagaId()).orElseThrow().getStatus()));
        // give the remaining duplicates time to be consumed, then verify nothing more was posted
        await().pollDelay(Duration.ofSeconds(5)).atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertEquals(0, new BigDecimal("250.00").compareTo(walletService.getWallet(wallet.walletId(), user).balance()));
            assertEquals(1, postingRepository.findFirstPage(wallet.walletId(), PageRequest.of(0, 10)).size());
            assertEquals(1, outboxRepository.findByAggregateIdOrderByCreatedAtAsc(String.valueOf(wallet.walletId())).stream()
                    .filter(e -> e.getEventType().equals(EventTypes.WALLET_BANK_LOAD_COMPLETED))
                    .count());
        });
    }

    private String envelope(String eventId, SagaResponse saga, Long walletId) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sagaId", saga.sagaId());
        payload.put("walletId", walletId);
        payload.put("accountId", "ACC-77889900");
        payload.put("amount", saga.amount());
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", EventTypes.BANKING_WALLET_LOAD_COMPLETED);
        envelope.put("version", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("source", "core-banking-service");
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("aggregateType", "ACCOUNT");
        envelope.put("aggregateId", "ACC-77889900");
        envelope.put("customerUserId", saga.walletId());
        envelope.put("payload", payload);
        return objectMapper.writeValueAsString(envelope);
    }
}
