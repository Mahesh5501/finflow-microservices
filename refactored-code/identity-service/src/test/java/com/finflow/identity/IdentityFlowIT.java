package com.finflow.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.identity.outbox.IdentityEventTypes;
import com.finflow.identity.outbox.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Files;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end register → verify → login → refresh (rotation + reuse) against real MySQL with the
 * Flyway baseline and {@code ddl-auto=validate}, so schema/entity drift fails here. Runs under
 * Failsafe ({@code mvn verify}); skipped automatically when Docker is unavailable.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IdentityFlowIT {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("identity")
            .withUsername("identity")
            .withPassword("identity-test");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("management.health.redis.enabled", () -> "true");
        registry.add("finflow.outbox.relay-enabled", () -> "false");
        registry.add("mail.enabled", () -> "false");
        String documentDir = Files.createTempDirectory("identity-it-docs").toString();
        registry.add("identity.documents.storage-dir", () -> documentDir);
    }

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private ResponseEntity<String> post(String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return rest.postForEntity(path, new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> getWithBearer(String path, String accessToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }

    @Test
    void flywayBaselineIsAppliedAndValidatesAgainstEntities() {
        Integer applied = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1", Integer.class);
        assertEquals(1, applied);
    }

    @Test
    void registerVerifyLoginRefreshAndReuseDetection() throws Exception {
        String email = "it-" + UUID.randomUUID() + "@finflow.test";

        ResponseEntity<String> register = post("/api/v1/auth/register",
                Map.of("email", email, "password", "password12", "fullName", "Integration Tester"));
        assertEquals(HttpStatus.CREATED, register.getStatusCode());
        JsonNode registered = json(register);
        long userId = registered.get("profile").get("userId").asLong();
        String verificationToken = registered.get("token").asText();

        assertEquals(HttpStatus.NO_CONTENT, post("/api/v1/auth/verify-email", Map.of("token", verificationToken)).getStatusCode());

        ResponseEntity<String> login = post("/api/v1/auth/login", Map.of("email", email, "password", "password12"));
        assertEquals(HttpStatus.OK, login.getStatusCode());
        JsonNode loginBody = json(login);
        String accessToken = loginBody.get("accessToken").asText();
        String refreshToken = loginBody.get("refreshToken").asText();
        assertEquals("PENDING_KYC", loginBody.get("customerStatus").asText());
        assertEquals("CUSTOMER", loginBody.get("roles").get(0).asText());
        assertNotNull(login.getHeaders().getFirst("X-Correlation-Id"));

        ResponseEntity<String> me = getWithBearer("/api/v1/customers/me", accessToken);
        assertEquals(HttpStatus.OK, me.getStatusCode());
        assertEquals("Integration Tester", json(me).get("fullName").asText());

        ResponseEntity<String> refresh = post("/api/v1/auth/refresh", Map.of("refreshToken", refreshToken));
        assertEquals(HttpStatus.OK, refresh.getStatusCode());
        String rotated = json(refresh).get("refreshToken").asText();
        assertNotEquals(refreshToken, rotated);

        ResponseEntity<String> reuse = post("/api/v1/auth/refresh", Map.of("refreshToken", refreshToken));
        assertEquals(HttpStatus.UNAUTHORIZED, reuse.getStatusCode());
        assertTrue(reuse.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertEquals("REFRESH_TOKEN_REUSED", json(reuse).get("code").asText());

        ResponseEntity<String> successorAfterReuse = post("/api/v1/auth/refresh", Map.of("refreshToken", rotated));
        assertEquals(HttpStatus.UNAUTHORIZED, successorAfterReuse.getStatusCode());

        assertTrue(outboxEventRepository.findByAggregateIdOrderByIdAsc(String.valueOf(userId)).stream()
                .anyMatch(event -> event.getEventType().equals(IdentityEventTypes.CUSTOMER_REGISTERED)));
    }

    @Test
    void publicEndpointsAreReachableAndProtectedOnesRequireToken() {
        assertEquals(HttpStatus.OK, rest.getForEntity("/.well-known/jwks.json", String.class).getStatusCode());
        assertEquals(HttpStatus.OK, rest.getForEntity("/v3/api-docs", String.class).getStatusCode());
        assertEquals(HttpStatus.OK, rest.getForEntity("/actuator/health", String.class).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, rest.getForEntity("/api/v1/customers/me", String.class).getStatusCode());
    }
}
