package com.finflow.banking.config;

import com.finflow.banking.messaging.MalformedEventException;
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
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    /** 3 retries with exponential backoff, then publish to {@code <topic>.DLT} (partition chosen by the producer). */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> {
                    log.error("Dead-lettering record topic={} partition={} offset={} error={}", record.topic(),
                            record.partition(), record.offset(), ex.getClass().getSimpleName());
                    return new TopicPartition(record.topic() + ".DLT", -1);
                });
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(1_000L);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(10_000L);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(MalformedEventException.class, DeserializationException.class);
        return handler;
    }

    @Bean
    @ConditionalOnProperty(name = "finflow.kafka.create-topics", havingValue = "true", matchIfMissing = true)
    public KafkaAdmin.NewTopics bankingTopics(
            @Value("${finflow.kafka.topics.banking-events:banking.events}") String bankingEvents,
            @Value("${finflow.kafka.topics.banking-commands:banking.commands}") String bankingCommands,
            @Value("${finflow.kafka.topics.identity-events:identity.events}") String identityEvents) {
        return new KafkaAdmin.NewTopics(
                topic(bankingEvents),
                topic(bankingCommands),
                topic(bankingCommands + ".DLT"),
                topic(identityEvents + ".DLT"));
    }

    private static NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }
}
