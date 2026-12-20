package com.finflow.banking.support;

import com.finflow.banking.account.api.dto.AccountDtos.AccountResponse;
import com.finflow.banking.account.api.dto.AccountDtos.OpenAccountRequest;
import com.finflow.banking.account.application.AccountService;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.security.Permissions;
import com.finflow.banking.transaction.api.dto.TransactionDtos.DepositRequest;
import com.finflow.banking.transaction.application.TransactionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

/**
 * Boots the full service against real MySQL 8.4 and Kafka. Containers are JVM-wide singletons (started once, reaped
 * by Ryuk) so every IT class shares one Spring context; tests isolate data by using fresh customer ids.
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    private static MySQLContainer<?> mysql;
    private static KafkaContainer kafka;

    @Autowired
    protected AccountService accountService;

    @Autowired
    protected TransactionService transactionService;

    @Autowired
    protected JdbcTemplate jdbc;

    private static synchronized void startContainers() {
        if (mysql == null) {
            mysql = new MySQLContainer<>(DockerImageName.parse("mysql:8.4"))
                    .withDatabaseName("account")
                    .withUsername("account_svc")
                    .withPassword("finflow");
            mysql.start();
        }
        if (kafka == null) {
            kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));
            kafka.start();
        }
    }

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        startContainers();
        registry.add("spring.datasource.url", () -> mysql.getJdbcUrl()
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    protected static long newCustomerId() {
        return ThreadLocalRandom.current().nextLong(1_000_000L, 9_000_000_000L);
    }

    protected static AuthenticatedUser customer(long userId) {
        return new AuthenticatedUser(userId, "it" + userId + "@example.com", List.of("CUSTOMER"),
                List.of(Permissions.ACCOUNTS_READ, Permissions.ACCOUNTS_WRITE), "ACTIVE");
    }

    protected static AuthenticatedUser teller() {
        return new AuthenticatedUser(1L, "teller@example.com", List.of("BANK_EMPLOYEE"),
                List.of(Permissions.ACCOUNTS_READ, Permissions.ACCOUNTS_MANAGE), null);
    }

    protected AccountResponse openFunded(AuthenticatedUser owner, AccountType type, String openingCash) {
        AccountResponse account = accountService.open(owner, new OpenAccountRequest(type, "INR", null));
        transactionService.deposit(teller(), UUID.randomUUID().toString(),
                new DepositRequest(account.accountNumber(), new BigDecimal(openingCash), "INR", "opening cash"));
        return account;
    }

    protected BigDecimal ledgerBalance(Long accountId) {
        return jdbc.queryForObject("select ledger_balance from accounts where id = ?", BigDecimal.class, accountId);
    }

    protected static void await(Duration timeout, BooleanSupplier condition, String description) throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Timed out waiting for: " + description);
    }
}
