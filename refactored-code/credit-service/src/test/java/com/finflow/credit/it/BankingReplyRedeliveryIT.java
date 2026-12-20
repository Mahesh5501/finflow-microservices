package com.finflow.credit.it;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.credit.banking.BankRequest;
import com.finflow.credit.banking.BankRequestRepository;
import com.finflow.credit.banking.BankingReplyHandler;
import com.finflow.credit.billing.application.CardPaymentService;
import com.finflow.credit.billing.domain.CardPayment;
import com.finflow.credit.billing.dto.CardPaymentRequest;
import com.finflow.credit.billing.dto.CardPaymentResponse;
import com.finflow.credit.billing.persistence.CardPaymentRepository;
import com.finflow.credit.card.application.CardTransactionService;
import com.finflow.credit.card.domain.SystemReferences;
import com.finflow.credit.card.dto.CardResponse;
import com.finflow.credit.card.dto.PurchaseRequest;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardTransactionRepository;
import com.finflow.credit.config.Topics;
import com.finflow.credit.messaging.ProcessedEventRepository;
import com.finflow.credit.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** A core-banking reply delivered twice (same eventId) and once more with a new eventId applies exactly once. */
class BankingReplyRedeliveryIT extends AbstractIntegrationTest {

    @Autowired
    private CardTransactionService transactions;
    @Autowired
    private CardPaymentService payments;
    @Autowired
    private CardPaymentRepository paymentRepository;
    @Autowired
    private BankRequestRepository bankRequests;
    @Autowired
    private CardAccountRepository accounts;
    @Autowired
    private CardTransactionRepository transactionRepository;
    @Autowired
    private ProcessedEventRepository processedEvents;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void redeliveredDebitCompletedIsAppliedOnce() throws Exception {
        AuthenticatedUser customer = newCustomer();
        CardResponse card = activeCard(customer, new BigDecimal("50000"));
        transactions.purchase(card.id(), new PurchaseRequest(new BigDecimal("4000.00"), "INR", "Travel Co", "4722",
                "ORDER-SAGA-1", null), customer);

        CardPaymentResponse payment = payments.initiate(card.cardAccountId(),
                new CardPaymentRequest("SB-0001-0002", CardPayment.Type.CUSTOM, new BigDecimal("1500.00")), customer);
        assertThat(payment.status()).isEqualTo(CardPayment.Status.PENDING);
        BankRequest request = bankRequests.findByRequestId(payment.bankRequestId()).orElseThrow();
        assertThat(request.getReferenceType()).isEqualTo(BankRequest.ReferenceType.CARD_PAYMENT);

        String eventId = UUID.randomUUID().toString();
        String reply = reply(eventId, request);
        kafka.send(Topics.BANKING_EVENTS, request.getAccountId(), reply).get();
        kafka.send(Topics.BANKING_EVENTS, request.getAccountId(), reply).get();
        kafka.send(Topics.BANKING_EVENTS, request.getAccountId(), reply(UUID.randomUUID().toString(), request)).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() ->
                assertThat(paymentRepository.findById(payment.id()).orElseThrow().getStatus())
                        .isEqualTo(CardPayment.Status.COMPLETED));
        await().pollDelay(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(processedEvents.count()).isGreaterThanOrEqualTo(2));

        assertThat(accounts.findById(card.cardAccountId()).orElseThrow().getOutstanding())
                .isEqualByComparingTo("2500.00");
        assertThat(transactionRepository.countByCardAccountIdAndMerchantReference(card.cardAccountId(),
                SystemReferences.payment(payment.id()))).isEqualTo(1);
        assertThat(bankRequests.findByRequestId(request.getRequestId()).orElseThrow().getStatus())
                .isEqualTo(BankRequest.Status.COMPLETED);
    }

    private String reply(String eventId, BankRequest request) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestId", request.getRequestId());
        payload.put("referenceType", request.getReferenceType().name());
        payload.put("referenceId", String.valueOf(request.getReferenceId()));
        payload.put("accountId", request.getAccountId());
        payload.put("amount", request.getAmount());
        payload.put("currency", request.getCurrency());
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", BankingReplyHandler.DEBIT_COMPLETED);
        envelope.put("version", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("source", "core-banking-service");
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("aggregateType", "TRANSACTION");
        envelope.put("aggregateId", request.getRequestId());
        envelope.put("customerUserId", request.getCustomerUserId());
        envelope.put("payload", payload);
        return objectMapper.writeValueAsString(envelope);
    }
}
