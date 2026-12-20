package com.finflow.wallet.it;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Shared MySQL 8 + Kafka (KRaft) containers for all {@code *IT} classes (singleton pattern so the cached
 * Spring context and the containers live for the whole failsafe run). Flyway owns the schema
 * ({@code ddl-auto=validate}), the outbox relay and Kafka listeners are on.
 * Subclasses add {@code @Testcontainers(disabledWithoutDocker = true)}.
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.admin.auto-create=true",
        "wallet.kafka.listeners-enabled=true",
        "finflow.outbox.enabled=true",
        "finflow.outbox.poll-ms=200",
        "wallet.saga.timeout-job-enabled=false"
})
@Import(AbstractContainersIT.TopicsConfig.class)
@AutoConfigureMockMvc
public abstract class AbstractContainersIT {

    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("wallet")
            .withUsername("wallet")
            .withPassword("wallet");

    private static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));

    private static synchronized void startContainers() {
        if (!MYSQL.isRunning()) {
            MYSQL.start();
        }
        if (!KAFKA.isRunning()) {
            KAFKA.start();
        }
    }

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        startContainers();
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @TestConfiguration
    static class TopicsConfig {

        @Bean
        NewTopic bankingEventsTopic() {
            return TopicBuilder.name("banking.events").partitions(3).replicas(1).build();
        }

        @Bean
        NewTopic identityEventsTopic() {
            return TopicBuilder.name("identity.events").partitions(3).replicas(1).build();
        }

        @Bean
        NewTopic bankingCommandsTopic() {
            return TopicBuilder.name("banking.commands").partitions(3).replicas(1).build();
        }
    }
}
