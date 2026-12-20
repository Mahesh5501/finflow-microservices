package com.finflow.credit.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.kafka.common.TopicPartition;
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

@Configuration
public class KafkaConfig {

    /**
     * Consumer errors: 3 retries with exponential backoff, then publish to {@code <topic>.DLT}. Poison messages
     * (unparseable JSON / missing envelope fields) skip retries. Picked up by Boot's listener container factory.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + Topics.DLT_SUFFIX, -1));
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(500L);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(5_000L);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(JsonProcessingException.class, IllegalArgumentException.class,
                DeserializationException.class);
        return handler;
    }

    @Bean
    @ConditionalOnProperty(name = "finflow.kafka.create-topics", havingValue = "true", matchIfMissing = true)
    public KafkaAdmin.NewTopics creditTopics() {
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name(Topics.CREDIT_EVENTS).partitions(3).replicas(1).build(),
                TopicBuilder.name(Topics.BANKING_COMMANDS).partitions(3).replicas(1).build(),
                TopicBuilder.name(Topics.BANKING_EVENTS).partitions(3).replicas(1).build(),
                TopicBuilder.name(Topics.IDENTITY_EVENTS).partitions(3).replicas(1).build(),
                TopicBuilder.name(Topics.BANKING_EVENTS + Topics.DLT_SUFFIX).partitions(1).replicas(1).build(),
                TopicBuilder.name(Topics.IDENTITY_EVENTS + Topics.DLT_SUFFIX).partitions(1).replicas(1).build());
    }
}
