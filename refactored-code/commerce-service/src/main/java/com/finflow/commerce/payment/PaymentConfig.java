package com.finflow.commerce.payment;

import com.finflow.commerce.observability.CorrelationId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Wallet-service HTTP client (only when {@code payment.provider=wallet}). Base URL from {@code WALLET_BASE_URL}.
 * Every outbound call carries {@code X-Correlation-Id} from the MDC.
 */
@Configuration
public class PaymentConfig {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    @Bean
    @ConditionalOnProperty(name = "payment.provider", havingValue = "wallet")
    RestClient walletRestClient(
            @Value("${wallet.base-url}") String baseUrl,
            @Value("${wallet.connect-timeout-ms:3000}") long connectTimeoutMs,
            @Value("${wallet.read-timeout-ms:10000}") long readTimeoutMs
    ) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .requestInterceptor(correlationIdInterceptor())
                .build();
    }

    static ClientHttpRequestInterceptor correlationIdInterceptor() {
        return (request, body, execution) -> {
            String correlationId = CorrelationId.current();
            if (correlationId != null && !request.getHeaders().containsKey(CorrelationId.HEADER)) {
                request.getHeaders().set(CorrelationId.HEADER, correlationId);
            }
            return execution.execute(request, body);
        };
    }
}
