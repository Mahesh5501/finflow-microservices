package com.finflow.wallet.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

/**
 * Consumer error handling: exponential backoff (3 retries by default) then {@code <topic>.DLT}.
 * Boot's listener container factory picks up the {@link CommonErrorHandler} bean automatically.
 */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    @Bean
    public CommonErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${wallet.kafka.error-handler.initial-interval-ms:1000}") long initialIntervalMs,
            @Value("${wallet.kafka.error-handler.multiplier:2.0}") double multiplier,
            @Value("${wallet.kafka.error-handler.max-retries:3}") int maxRetries
    ) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> {
                    log.warn("Sending record to DLT topic={} partition={} offset={} cause={}",
                            record.topic(), record.partition(), record.offset(), ex.getClass().getSimpleName());
                    // negative partition → let the producer pick, so DLTs need not mirror source partition counts
                    return new TopicPartition(record.topic() + ".DLT", -1);
                });
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(maxRetries);
        backOff.setInitialInterval(initialIntervalMs);
        backOff.setMultiplier(multiplier);
        backOff.setMaxInterval(30_000L);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(MalformedEventException.class, JsonProcessingException.class);
        return handler;
    }

    @Bean
    public NewTopic walletEventsTopic(@Value("${wallet.kafka.topics.wallet-events}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic bankingEventsDltTopic(@Value("${wallet.kafka.topics.banking-events}") String topic) {
        return TopicBuilder.name(topic + ".DLT").partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic identityEventsDltTopic(@Value("${wallet.kafka.topics.identity-events}") String topic) {
        return TopicBuilder.name(topic + ".DLT").partitions(1).replicas(1).build();
    }
}
