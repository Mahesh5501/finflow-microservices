package com.finflow.notification.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.util.backoff.ExponentialBackOff;

import java.util.Arrays;
import java.util.stream.Stream;

/**
 * DefaultErrorHandler: exponential backoff (3 retries by default), then DeadLetterPublishingRecoverer to
 * {@code <topic>.DLT}. Contract violations skip retries. Boot wires this bean into the listener factory.
 */
@Configuration
public class KafkaErrorHandlingConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaErrorHandlingConfig.class);

    @Bean
    DefaultErrorHandler kafkaErrorHandler(
            KafkaTemplate<?, ?> kafkaTemplate,
            @Value("${notification.dlt.retries:3}") int retries,
            @Value("${notification.dlt.initial-backoff-ms:1000}") long initialBackoffMs,
            @Value("${notification.dlt.multiplier:2.0}") double multiplier
    ) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, ex) -> {
                    log.warn("Publishing to DLT topic={}.DLT partition={} offset={} cause={}",
                            record.topic(), record.partition(), record.offset(), rootCauseName(ex));
                    return new TopicPartition(record.topic() + ".DLT", -1);
                });
        ExponentialBackOff backOff = new ExponentialBackOffWithMaxRetries(retries);
        backOff.setInitialInterval(initialBackoffMs);
        backOff.setMultiplier(multiplier);
        backOff.setMaxInterval(30_000L);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(NonRetryableEventException.class, DeserializationException.class);
        return handler;
    }

    @Bean
    @ConditionalOnProperty(name = "notification.kafka-enabled", havingValue = "true", matchIfMissing = true)
    KafkaAdmin.NewTopics notificationTopics(@Value("${notification.topics}") String topics) {
        return new KafkaAdmin.NewTopics(Arrays.stream(topics.split(","))
                .map(String::trim)
                .filter(topic -> !topic.isEmpty())
                .flatMap(topic -> Stream.of(topic, topic + ".DLT"))
                .map(topic -> TopicBuilder.name(topic).partitions(3).replicas(1).build())
                .toArray(NewTopic[]::new));
    }

    private static String rootCauseName(Throwable ex) {
        Throwable current = ex;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getClass().getSimpleName();
    }
}
