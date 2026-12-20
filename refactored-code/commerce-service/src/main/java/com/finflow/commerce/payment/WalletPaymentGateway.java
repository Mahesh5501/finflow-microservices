package com.finflow.commerce.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Payment adapter over wallet-service order-scoped merchant payments, called with the caller's JWT:
 * <ul>
 *   <li>{@code GET  /api/v1/users/{userId}/wallet}</li>
 *   <li>{@code POST /api/v1/wallets/{walletId}/payments} (capture, one row per order, {@code Idempotency-Key: commerce-pay-{orderId}})</li>
 *   <li>{@code POST /api/v1/payments/orders/{orderId}/refunds} (capped refund, {@code Idempotency-Key: commerce-refund-{orderId}})</li>
 * </ul>
 * Every call is idempotent (GET, or POST with a stable per-order key that wallet dedupes), so the Resilience4j
 * retry may re-send it. Retries fire only on transport failures ({@link ResourceAccessException}); HTTP 4xx/5xx
 * responses are never retried. The circuit breaker counts transport failures and 5xx; an open circuit maps to
 * UNCERTAIN, so stock stays reserved and the customer can retry {@code /pay} later.
 * The correlation id header is added by the RestClient interceptor in {@link PaymentConfig}.
 */
@Component
@ConditionalOnProperty(name = "payment.provider", havingValue = "wallet")
public class WalletPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(WalletPaymentGateway.class);
    static final String RESILIENCE_NAME = "walletService";

    private final RestClient walletRestClient;
    private final ObjectMapper objectMapper;
    private final Retry retry;
    private final CircuitBreaker circuitBreaker;

    @Autowired
    public WalletPaymentGateway(
            RestClient walletRestClient,
            ObjectMapper objectMapper,
            ObjectProvider<RetryRegistry> retryRegistry,
            ObjectProvider<CircuitBreakerRegistry> circuitBreakerRegistry
    ) {
        this.walletRestClient = walletRestClient;
        this.objectMapper = objectMapper;
        RetryRegistry retries = retryRegistry.getIfAvailable(() -> RetryRegistry.of(defaultRetryConfig()));
        CircuitBreakerRegistry breakers = circuitBreakerRegistry.getIfAvailable(CircuitBreakerRegistry::ofDefaults);
        this.retry = retries.retry(RESILIENCE_NAME, defaultRetryConfig());
        this.circuitBreaker = breakers.circuitBreaker(RESILIENCE_NAME);
    }

    /** Test/standalone constructor with built-in resilience defaults. */
    public WalletPaymentGateway(RestClient walletRestClient, ObjectMapper objectMapper) {
        this.walletRestClient = walletRestClient;
        this.objectMapper = objectMapper;
        this.retry = Retry.of(RESILIENCE_NAME, defaultRetryConfig());
        this.circuitBreaker = CircuitBreaker.ofDefaults(RESILIENCE_NAME);
    }

    static RetryConfig defaultRetryConfig() {
        return RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(250))
                .retryExceptions(ResourceAccessException.class)
                .build();
    }

    @Override
    public PaymentResult charge(PaymentChargeRequest request) {
        requireToken(request.accessToken());
        try {
            WalletView wallet = getOwnWallet(request.customerUserId(), request.accessToken());
            if (!wallet.currency().equalsIgnoreCase(request.currencyCode())) {
                return PaymentResult.declined("CURRENCY_MISMATCH");
            }
            CaptureView capture = capture(wallet.walletId(), request);
            Long journalId = capture.captureJournalId() != null ? capture.captureJournalId() : capture.paymentId();
            return PaymentResult.approved(wallet.walletId(), journalId);
        } catch (WalletDeclineException ex) {
            return PaymentResult.declined(ex.code());
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().is4xxClientError()) {
                return PaymentResult.declined(readCode(ex));
            }
            log.warn("Wallet charge uncertain key={} status={}", request.idempotencyKey(), ex.getStatusCode());
            return PaymentResult.uncertain("WALLET_UNAVAILABLE");
        } catch (Exception ex) {
            log.warn("Wallet charge uncertain key={}: {}", request.idempotencyKey(), ex.getClass().getSimpleName());
            return PaymentResult.uncertain("WALLET_UNAVAILABLE");
        }
    }

    @Override
    public PaymentResult refund(PaymentRefundRequest request) {
        requireToken(request.accessToken());
        Long walletId = request.walletId();
        try {
            if (walletId == null) {
                walletId = getOwnWallet(request.customerUserId(), request.accessToken()).walletId();
            }
            RefundView refund = refundOrder(request.orderId(), toWalletMoney(request.amount()),
                    request.idempotencyKey(), request.accessToken());
            Long journalId = refund.journalId() != null ? refund.journalId() : refund.refundId();
            return PaymentResult.approved(walletId, journalId);
        } catch (WalletDeclineException ex) {
            return PaymentResult.declined(ex.code());
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().is4xxClientError()) {
                return PaymentResult.declined(readCode(ex));
            }
            log.warn("Wallet refund uncertain key={} status={}", request.idempotencyKey(), ex.getStatusCode());
            return PaymentResult.uncertain("WALLET_UNAVAILABLE");
        } catch (Exception ex) {
            log.warn("Wallet refund uncertain key={}: {}", request.idempotencyKey(), ex.getClass().getSimpleName());
            return PaymentResult.uncertain("WALLET_UNAVAILABLE");
        }
    }

    private WalletView getOwnWallet(Long userId, String accessToken) {
        try {
            return resilient(() -> walletRestClient.get()
                    .uri("/api/v1/users/{userId}/wallet", userId)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                    .retrieve()
                    .body(WalletView.class));
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                throw new WalletDeclineException("WALLET_NOT_FOUND");
            }
            throw ex;
        }
    }

    private CaptureView capture(Long walletId, PaymentChargeRequest request) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("orderId", String.valueOf(request.orderId()));
        body.put("amount", toWalletMoney(request.amount()));
        if (request.merchantOrgId() != null) {
            body.put("merchantOrgId", request.merchantOrgId());
        }
        body.put("description", "Commerce order " + request.orderId());
        try {
            return resilient(() -> walletRestClient.post()
                    .uri("/api/v1/wallets/{walletId}/payments", walletId)
                    .header(HttpHeaders.AUTHORIZATION, bearer(request.accessToken()))
                    .header(PaymentConfig.IDEMPOTENCY_KEY_HEADER, request.idempotencyKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(CaptureView.class));
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 422 || ex.getStatusCode().value() == 409) {
                throw new WalletDeclineException(readCode(ex));
            }
            throw ex;
        }
    }

    private RefundView refundOrder(Long orderId, BigDecimal amount, String idempotencyKey, String accessToken) {
        if (orderId == null) {
            throw new WalletDeclineException("ORDER_ID_REQUIRED");
        }
        Map<String, Object> body = Map.of(
                "amount", amount,
                "reason", "Commerce refund",
                "refundReference", idempotencyKey
        );
        try {
            return resilient(() -> walletRestClient.post()
                    .uri("/api/v1/payments/orders/{orderId}/refunds", String.valueOf(orderId))
                    .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                    .header(PaymentConfig.IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(RefundView.class));
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 422 || ex.getStatusCode().value() == 409) {
                throw new WalletDeclineException(readCode(ex));
            }
            throw ex;
        }
    }

    /**
     * Only for idempotent calls. 4xx responses are recorded as circuit-breaker successes (business outcomes).
     */
    private <T> T resilient(Supplier<T> call) {
        Supplier<Outcome<T>> guarded = () -> {
            try {
                return new Outcome<>(call.get(), null);
            } catch (RestClientResponseException ex) {
                if (ex.getStatusCode().is4xxClientError()) {
                    return new Outcome<>(null, ex);
                }
                throw ex;
            }
        };
        Outcome<T> outcome = Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(circuitBreaker, guarded))
                .get();
        if (outcome.clientError() != null) {
            throw outcome.clientError();
        }
        return outcome.value();
    }

    private record Outcome<T>(T value, RestClientResponseException clientError) {
    }

    private String readCode(RestClientResponseException ex) {
        try {
            JsonNode node = objectMapper.readTree(ex.getResponseBodyAsString());
            if (node.hasNonNull("code")) {
                return node.get("code").asText();
            }
        } catch (Exception ignored) {
            // Non-JSON error bodies fall back to the generic code.
        }
        return "WALLET_REJECTED";
    }

    private static void requireToken(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new WalletDeclineException("MISSING_ACCESS_TOKEN");
        }
    }

    private static String bearer(String accessToken) {
        return accessToken.startsWith("Bearer ") ? accessToken : "Bearer " + accessToken;
    }

    /** Wallet integration API accepts 2-decimal amounts; commerce keeps DECIMAL(19,4) internally. */
    private static BigDecimal toWalletMoney(BigDecimal commerceAmount) {
        if (commerceAmount == null) {
            throw new IllegalArgumentException("amount is required");
        }
        return commerceAmount.setScale(2, RoundingMode.HALF_EVEN);
    }

    public record WalletView(Long walletId, Long userId, String currency) {
    }

    public record CaptureView(Long paymentId, Long walletId, Long captureJournalId) {
    }

    public record RefundView(Long refundId, Long walletId, Long journalId) {
    }

    private static final class WalletDeclineException extends RuntimeException {
        private final String code;

        private WalletDeclineException(String code) {
            super(code);
            this.code = code;
        }

        private String code() {
            return code;
        }
    }
}
