package com.finflow.commerce.integration.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Default transport when Kafka is disabled (local runs and fast tests): logs envelope metadata only.
 */
@Component
@ConditionalOnProperty(name = "commerce.events.kafka-enabled", havingValue = "false", matchIfMissing = true)
public class LoggingCommerceEventPublisher implements DomainEventTransport {

    private static final Logger log = LoggerFactory.getLogger(LoggingCommerceEventPublisher.class);

    @Override
    public void send(DomainEventOutbox row) {
        log.info("commerce.event eventId={} type={} aggregate={}:{} correlationId={}",
                row.getEventId(), row.getEventType(), row.getAggregateType(), row.getAggregateKey(),
                row.getCorrelationId());
    }
}
