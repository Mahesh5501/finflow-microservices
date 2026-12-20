package com.finflow.banking.saga;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.banking.account.api.dto.AccountDtos.AccountResponse;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.messaging.EventTypes;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class WalletLoadRedeliveryIT extends AbstractIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${finflow.kafka.topics.banking-commands}")
    private String commandsTopic;

    @Test
    void redeliveredAndRepublishedWalletLoadPostsOnce() throws Exception {
        long userId = newCustomerId();
        AuthenticatedUser owner = customer(userId);
        AccountResponse account = openFunded(owner, AccountType.SAVINGS, "5000.00");
        String sagaId = UUID.randomUUID().toString();
        String firstEventId = UUID.randomUUID().toString();

        send(sagaId, command(firstEventId, sagaId, account.accountNumber(), userId, "1500.00"));
        await(TIMEOUT, () -> replies(sagaId, EventTypes.WALLET_LOAD_COMPLETED) == 1, "first wallet-load reply");

        // Same message redelivered (consumer crash before offset commit), then the saga re-publishes with a new eventId.
        send(sagaId, command(firstEventId, sagaId, account.accountNumber(), userId, "1500.00"));
        send(sagaId, command(UUID.randomUUID().toString(), sagaId, account.accountNumber(), userId, "1500.00"));
        await(TIMEOUT, () -> replies(sagaId, EventTypes.WALLET_LOAD_COMPLETED) == 2, "re-emitted wallet-load reply");

        assertThat(walletLoadJournals(sagaId)).isEqualTo(1);
        assertThat(ledgerBalance(account.id())).isEqualByComparingTo("3500.00");
        assertThat(jdbc.queryForObject(
                "select status from saga_requests where request_type = 'WALLET_LOAD' and request_id = ?",
                String.class, sagaId)).isEqualTo("COMPLETED");
        assertThat(replies(sagaId, EventTypes.WALLET_LOAD_FAILED)).isZero();
    }

    @Test
    void insufficientFundsProducesFailedReplyAndNoPosting() throws Exception {
        long userId = newCustomerId();
        AccountResponse account = openFunded(customer(userId), AccountType.SAVINGS, "2000.00");
        String sagaId = UUID.randomUUID().toString();

        send(sagaId, command(UUID.randomUUID().toString(), sagaId, account.accountNumber(), userId, "1500.00"));
        await(TIMEOUT, () -> replies(sagaId, EventTypes.WALLET_LOAD_FAILED) == 1, "wallet-load failed reply");

        assertThat(walletLoadJournals(sagaId)).isZero();
        assertThat(ledgerBalance(account.id())).isEqualByComparingTo("2000.00");
        String payload = jdbc.queryForObject(
                "select payload from outbox_events where aggregate_id = ? and event_type = ?",
                String.class, sagaId, EventTypes.WALLET_LOAD_FAILED);
        assertThat(objectMapper.readTree(payload).path("payload").path("reason").asText())
                .isEqualTo("INSUFFICIENT_FUNDS");
    }

    private String command(String eventId, String sagaId, String accountNumber, long userId, String amount)
            throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sagaId", sagaId);
        payload.put("walletId", "wallet-" + userId);
        payload.put("customerUserId", userId);
        payload.put("accountId", accountNumber);
        payload.put("amount", amount);
        payload.put("currency", "INR");

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", EventTypes.WALLET_LOAD_REQUESTED);
        envelope.put("version", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("source", "wallet-service");
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("aggregateType", "WALLET_SAGA");
        envelope.put("aggregateId", sagaId);
        envelope.put("customerUserId", userId);
        envelope.put("payload", payload);
        return objectMapper.writeValueAsString(envelope);
    }

    private void send(String key, String message) throws Exception {
        kafkaTemplate.send(commandsTopic, key, message).get(30, TimeUnit.SECONDS);
    }

    private int replies(String sagaId, String eventType) {
        return jdbc.queryForObject("select count(*) from outbox_events where aggregate_id = ? and event_type = ?",
                Integer.class, sagaId, eventType);
    }

    private int walletLoadJournals(String sagaId) {
        return jdbc.queryForObject("select count(*) from journal_entries where type = 'WALLET_LOAD' and reference = ?",
                Integer.class, sagaId);
    }
}
