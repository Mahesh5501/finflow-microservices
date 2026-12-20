package com.finflow.credit.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.credit.banking.BankingReplyHandler;
import com.finflow.credit.common.CorrelationIdFilter;
import com.finflow.credit.config.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "finflow.kafka.listeners-enabled", havingValue = "true", matchIfMissing = true)
public class BankingEventsListener {

    private final ObjectMapper objectMapper;
    private final BankingReplyHandler handler;

    public BankingEventsListener(ObjectMapper objectMapper, BankingReplyHandler handler) {
        this.objectMapper = objectMapper;
        this.handler = handler;
    }

    @KafkaListener(id = "lending-banking-events", topics = Topics.BANKING_EVENTS,
            groupId = "${spring.kafka.consumer.group-id:credit-service}")
    public void onMessage(ConsumerRecord<String, String> record) throws JsonProcessingException {
        EventEnvelope event = EventEnvelope.parse(objectMapper, record.value());
        if (!BankingReplyHandler.handles(event.eventType())) {
            return;
        }
        if (event.correlationId() != null) {
            MDC.put(CorrelationIdFilter.MDC_KEY, event.correlationId());
        }
        try {
            handler.handle(event);
        } finally {
            MDC.remove(CorrelationIdFilter.MDC_KEY);
        }
    }
}
