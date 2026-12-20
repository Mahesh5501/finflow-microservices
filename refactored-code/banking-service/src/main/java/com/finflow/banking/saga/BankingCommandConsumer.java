package com.finflow.banking.saga;

import com.finflow.banking.messaging.KafkaMdc;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class BankingCommandConsumer {

    private final BankingCommandHandler handler;

    public BankingCommandConsumer(BankingCommandHandler handler) {
        this.handler = handler;
    }

    @KafkaListener(id = "account-commands",
            topics = "${finflow.kafka.topics.banking-commands:banking.commands}",
            groupId = "${spring.kafka.consumer.group-id:banking-service}",
            autoStartup = "${finflow.kafka.listeners-enabled:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        KafkaMdc.bind(record);
        try {
            handler.handle(record.value());
        } finally {
            KafkaMdc.clear();
        }
    }
}
