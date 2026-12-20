package com.finflow.credit.it;

import com.finflow.credit.card.application.CardApplicationService;
import com.finflow.credit.card.application.CardService;
import com.finflow.credit.card.domain.CardApplicationStatus;
import com.finflow.credit.card.dto.ActivateCardRequest;
import com.finflow.credit.card.dto.CardApplicationRequest;
import com.finflow.credit.card.dto.CardApplicationResponse;
import com.finflow.credit.card.dto.CardResponse;
import com.finflow.credit.scoring.EmploymentType;
import com.finflow.credit.security.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import com.finflow.credit.security.JwksKeyProvider;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real MySQL 8.4 (Flyway + Hibernate validate) and Kafka. Skipped automatically when Docker is unavailable.
 * Containers are shared by all IT classes in the JVM.
 */
@SpringBootTest(properties = {
        "finflow.scheduling.enabled=false",
        "finflow.outbox.poll-ms=200",
        "identity.jwks-url=http://localhost:1/unused"
})
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractIntegrationTest {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("lending")
            .withUsername("lending_svc")
            .withPassword("finflow");

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.1");

    private static final AtomicLong USER_IDS = new AtomicLong(System.nanoTime() % 1_000_000L * 1000L);

    @MockitoBean
    protected JwksKeyProvider jwksKeyProvider;

    @Autowired
    protected CardApplicationService cardApplications;

    @Autowired
    protected CardService cardService;

    protected static AuthenticatedUser newCustomer() {
        return new AuthenticatedUser(USER_IDS.incrementAndGet(), "it@example.com", List.of("CUSTOMER"),
                List.of("cards:read", "cards:write", "loans:read", "loans:write"), "KYC_VERIFIED");
    }

    /** Applies (auto-approved PLATINUM), activates the issued card and returns it. */
    protected CardResponse activeCard(AuthenticatedUser customer, BigDecimal requestedLimit) {
        CardApplicationResponse application = cardApplications.apply(new CardApplicationRequest(
                new BigDecimal("1200000"), EmploymentType.SALARIED, LocalDate.of(1990, 1, 1),
                new BigDecimal("10000"), requestedLimit, "INR"), customer);
        assertThat(application.status()).isEqualTo(CardApplicationStatus.APPROVED);
        CardResponse issued = application.card();
        return cardService.activate(issued.id(), new ActivateCardRequest(issued.last4(), issued.expiryMonth(),
                issued.expiryYear()), customer);
    }
}
