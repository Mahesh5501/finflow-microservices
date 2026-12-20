package com.finflow.chat.chat.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Properties;

@Component
public class ChatEventPublisher {

    private final ObjectMapper objectMapper;
    private final String topic;
    private final KafkaProducer<String, String> producer;

    public ChatEventPublisher(ObjectMapper objectMapper,
                              @Value("${chat.kafka-enabled:false}") boolean enabled,
                              @Value("${chat.kafka-bootstrap:localhost:9092}") String bootstrap,
                              @Value("${chat.kafka-topic:chat.messages}") String topic) {
        this.objectMapper = objectMapper;
        this.topic = topic;
        if (!enabled) {
            this.producer = null;
            return;
        }
        Properties properties = new Properties();
        properties.put("bootstrap.servers", bootstrap);
        properties.put("key.serializer", StringSerializer.class.getName());
        properties.put("value.serializer", StringSerializer.class.getName());
        properties.put("acks", "all");
        this.producer = new KafkaProducer<>(properties);
    }

    public void publish(MessageView message) {
        if (producer == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(message);
            producer.send(new ProducerRecord<>(topic, String.valueOf(message.conversationId()), json));
        } catch (Exception ignored) {
            // Live delivery already happened. A missed event can be rebuilt from the message table.
        }
    }
}
