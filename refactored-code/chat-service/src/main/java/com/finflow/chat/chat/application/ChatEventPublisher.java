package com.finflow.chat.chat.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/**
 * Tells the notification inbox about a new message. The socket still delivers it live.
 * One envelope per other member, on {@code chat.messages}, in the same shape the inbox already reads.
 */
@Component
public class ChatEventPublisher {

    static final String EVENT_TYPE = "chat.message.received";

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

    public void publish(MessageView message, List<Long> recipients) {
        if (producer == null || recipients == null || recipients.isEmpty()) {
            return;
        }
        for (String json : envelopes(objectMapper, message, recipients)) {
            try {
                producer.send(new ProducerRecord<>(topic, String.valueOf(message.conversationId()), json));
            } catch (Exception ignored) {
                // The message is already stored and pushed on the socket.
            }
        }
    }

    static List<String> envelopes(ObjectMapper objectMapper, MessageView message, List<Long> recipients) {
        List<String> json = new ArrayList<>();
        String body = message.body() == null ? "" : message.body();
        if (body.length() > 180) {
            body = body.substring(0, 180);
        }
        for (Long recipient : recipients) {
            if (recipient == null || recipient.equals(message.senderUserId())) {
                continue;
            }
            ObjectNode envelope = objectMapper.createObjectNode();
            envelope.put("eventId", UUID.randomUUID().toString());
            envelope.put("eventType", EVENT_TYPE);
            envelope.put("version", 1);
            envelope.put("occurredAt", Instant.now().toString());
            envelope.put("source", "chat-service");
            envelope.put("correlationId", UUID.randomUUID().toString());
            envelope.put("aggregateType", "CONVERSATION");
            envelope.put("aggregateId", String.valueOf(message.conversationId()));
            envelope.put("customerUserId", recipient);
            ObjectNode payload = envelope.putObject("payload");
            payload.put("messageId", message.messageId());
            payload.put("conversationId", message.conversationId());
            payload.put("senderUserId", message.senderUserId());
            payload.put("body", body);
            try {
                json.add(objectMapper.writeValueAsString(envelope));
            } catch (Exception ex) {
                throw new IllegalStateException("Cannot write chat event", ex);
            }
        }
        return json;
    }
}
