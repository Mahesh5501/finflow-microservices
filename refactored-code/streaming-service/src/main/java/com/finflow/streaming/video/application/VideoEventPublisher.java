package com.finflow.streaming.video.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.finflow.streaming.video.domain.Video;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Properties;
import java.util.UUID;

/**
 * Tells the notification inbox when a video first goes live. Bytes stay in object storage.
 */
@Component
public class VideoEventPublisher {

    static final String EVENT_TYPE = "stream.video.published";

    private final ObjectMapper objectMapper;
    private final String topic;
    private final KafkaProducer<String, String> producer;

    public VideoEventPublisher(ObjectMapper objectMapper,
                               @Value("${stream.kafka-enabled:false}") boolean enabled,
                               @Value("${stream.kafka-bootstrap:localhost:9092}") String bootstrap,
                               @Value("${stream.kafka-topic:stream.events}") String topic) {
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

    public void published(Video video) {
        if (producer == null) {
            return;
        }
        try {
            producer.send(new ProducerRecord<>(topic, String.valueOf(video.getId()), envelope(objectMapper, video)));
        } catch (Exception ignored) {
            // The catalogue row is already published. The inbox can miss this one.
        }
    }

    static String envelope(ObjectMapper objectMapper, Video video) {
        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("eventId", UUID.randomUUID().toString());
        envelope.put("eventType", EVENT_TYPE);
        envelope.put("version", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("source", "streaming-service");
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("aggregateType", "VIDEO");
        envelope.put("aggregateId", String.valueOf(video.getId()));
        envelope.put("customerUserId", video.getOwnerUserId());
        ObjectNode payload = envelope.putObject("payload");
        payload.put("videoId", video.getId());
        payload.put("title", video.getTitle());
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot write video event", ex);
        }
    }
}
