package com.finflow.commerce.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Optional;

/** Calls wallet {@code /internal/v1/payments/orders/{orderId}} with the shared internal token. */
@Component
@ConditionalOnProperty(name = "payment.provider", havingValue = "wallet")
public class HttpWalletCaptureProbe implements WalletCaptureProbe {

    private static final Logger log = LoggerFactory.getLogger(HttpWalletCaptureProbe.class);
    static final String INTERNAL_HEADER = "X-Internal-Token";

    private final RestClient walletRestClient;
    private final ObjectMapper objectMapper;
    private final String internalToken;

    public HttpWalletCaptureProbe(
            RestClient walletRestClient,
            ObjectMapper objectMapper,
            @Value("${wallet.internal-token:}") String internalToken
    ) {
        this.walletRestClient = walletRestClient;
        this.objectMapper = objectMapper;
        this.internalToken = internalToken == null ? "" : internalToken;
    }

    @Override
    public Optional<CapturedPayment> find(long orderId) {
        try {
            String body = walletRestClient.get()
                    .uri("/internal/v1/payments/orders/{orderId}", String.valueOf(orderId))
                    .header(INTERNAL_HEADER, internalToken)
                    .retrieve()
                    .body(String.class);
            JsonNode node = objectMapper.readTree(body == null ? "{}" : body);
            long walletId = node.path("walletId").asLong(0);
            long journalId = node.path("captureJournalId").asLong(node.path("paymentId").asLong(0));
            if (walletId <= 0 || journalId <= 0) {
                return Optional.empty();
            }
            return Optional.of(new CapturedPayment(walletId, journalId, node.path("status").asText("")));
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                return Optional.empty();
            }
            log.warn("Wallet capture lookup failed orderId={} status={}", orderId, ex.getStatusCode().value());
            return Optional.empty();
        } catch (Exception ex) {
            log.warn("Wallet capture lookup failed orderId={}: {}", orderId, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public boolean refundRemaining(long orderId, String idempotencyKey) {
        try {
            walletRestClient.post()
                    .uri("/internal/v1/payments/orders/{orderId}/refunds", String.valueOf(orderId))
                    .header(INTERNAL_HEADER, internalToken)
                    .header(PaymentConfig.IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 422) {
                return true;
            }
            log.warn("Compensating refund failed orderId={} status={}", orderId, ex.getStatusCode().value());
            return false;
        } catch (Exception ex) {
            log.warn("Compensating refund failed orderId={}: {}", orderId, ex.getClass().getSimpleName());
            return false;
        }
    }
}
