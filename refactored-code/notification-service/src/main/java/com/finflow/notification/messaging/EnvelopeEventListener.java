package com.finflow.notification.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.notification.common.CorrelationId;
import com.finflow.notification.event.EventEnvelope;
import com.finflow.notification.notification.application.EventIngestionService;
import com.finflow.notification.notification.application.IngestionResult;
import com.finflow.notification.notification.application.NotificationDispatcher;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Single generic consumer for identity/banking/credit/wallet/commerce events (String JSON envelopes).
 * The record is acknowledged after the ingestion transaction commits; delivery happens afterwards and its
 * failures are handled by the notification retry lifecycle, not by Kafka redelivery.
 */
@Component
public class EnvelopeEventListener {

    private static final Logger log = LoggerFactory.getLogger(EnvelopeEventListener.class);

    private final ObjectMapper objectMapper;
    private final EventIngestionService ingestionService;
    private final NotificationDispatcher dispatcher;

    public EnvelopeEventListener(
            ObjectMapper objectMapper,
            EventIngestionService ingestionService,
            NotificationDispatcher dispatcher
    ) {
        this.objectMapper = objectMapper;
        this.ingestionService = ingestionService;
        this.dispatcher = dispatcher;
    }

    @KafkaListener(
            id = "notification-envelope-consumer",
            topics = "#{'${notification.topics}'.split(',')}",
            autoStartup = "${notification.kafka-enabled:true}"
    )
    public void onEvent(ConsumerRecord<String, String> record) {
        String headerCorrelationId = headerValue(record, CorrelationId.HEADER);
        if (headerCorrelationId == null) {
            headerCorrelationId = headerValue(record, CorrelationId.MDC_KEY);
        }
        CorrelationId.put(CorrelationId.sanitizeOrGenerate(headerCorrelationId));
        try {
            EventEnvelope envelope = parse(record);
            if (headerCorrelationId == null && envelope.correlationId() != null) {
                CorrelationId.put(CorrelationId.sanitizeOrGenerate(envelope.correlationId()));
            }
            MDC.put("eventId", envelope.eventId());
            MDC.put("eventType", envelope.eventType());
            log.debug("Event received topic={} partition={} offset={} eventType={} eventId={}",
                    record.topic(), record.partition(), record.offset(), envelope.eventType(), envelope.eventId());

            IngestionResult result = ingestionService.ingest(envelope, record.topic());
            for (Long notificationId : result.dispatchIds()) {
                dispatcher.dispatchQuietly(notificationId);
            }
        } finally {
            MDC.remove("eventId");
            MDC.remove("eventType");
            CorrelationId.clear();
        }
    }

    private EventEnvelope parse(ConsumerRecord<String, String> record) {
        if (record.value() == null || record.value().isBlank()) {
            throw new NonRetryableEventException("Empty event value at " + position(record));
        }
        EventEnvelope envelope;
        try {
            envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
        } catch (JsonProcessingException ex) {
            throw new NonRetryableEventException("Malformed event envelope at " + position(record), ex);
        }
        if (envelope.eventId() == null || envelope.eventId().isBlank() || envelope.eventId().length() > 64) {
            throw new NonRetryableEventException("Envelope without valid eventId at " + position(record));
        }
        if (envelope.eventType() == null || envelope.eventType().isBlank()) {
            throw new NonRetryableEventException("Envelope without eventType at " + position(record));
        }
        return envelope;
    }

    private static String position(ConsumerRecord<String, String> record) {
        return record.topic() + "-" + record.partition() + "@" + record.offset();
    }

    private static String headerValue(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        if (header == null || header.value() == null) {
            return null;
        }
        String value = new String(header.value(), StandardCharsets.UTF_8);
        return value.isBlank() ? null : value;
    }
}
