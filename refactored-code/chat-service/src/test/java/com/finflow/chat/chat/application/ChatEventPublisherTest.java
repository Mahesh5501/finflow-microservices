package com.finflow.chat.chat.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChatEventPublisherTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void oneInboxEventPerOtherMember() throws Exception {
        MessageView message = new MessageView(9L, 4L, 1L, "hello", Instant.parse("2026-12-20T12:00:00Z"));
        List<String> envelopes = ChatEventPublisher.envelopes(mapper, message, List.of(1L, 2L, 3L));

        assertThat(envelopes).hasSize(2);
        JsonNode first = mapper.readTree(envelopes.get(0));
        assertThat(first.get("eventType").asText()).isEqualTo("chat.message.received");
        assertThat(first.get("customerUserId").asLong()).isEqualTo(2L);
        assertThat(first.get("payload").get("senderUserId").asLong()).isEqualTo(1L);
        assertThat(first.get("payload").get("body").asText()).isEqualTo("hello");
        assertThat(mapper.readTree(envelopes.get(1)).get("customerUserId").asLong()).isEqualTo(3L);
    }
}
