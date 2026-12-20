package com.finflow.banking.messaging;

import com.finflow.banking.common.web.CorrelationIdFilter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Puts the inbound correlation id (Kafka header) into MDC for the duration of a listener call. */
public final class KafkaMdc {

    private KafkaMdc() {
    }

    public static void bind(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader(CorrelationIdFilter.HEADER);
        String correlationId = header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
        if (correlationId == null || correlationId.isBlank() || correlationId.length() > 64) {
            correlationId = UUID.randomUUID().toString();
        }
        MDC.put(CorrelationIdFilter.MDC_KEY, correlationId);
    }

    public static void clear() {
        MDC.remove(CorrelationIdFilter.MDC_KEY);
    }
}
