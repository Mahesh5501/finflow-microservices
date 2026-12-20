package com.finflow.chat.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class ChatFlowTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @LocalServerPort private int port;

    @Test
    void twoPeopleShareAConversationAndTheListenerReceivesTheMessage() throws Exception {
        String created = mvc.perform(post("/api/v1/chat/conversations")
                        .header("X-Test-User-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"peerUserId\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.peerUserId").value(2))
                .andReturn().getResponse().getContentAsString();
        long conversationId = objectMapper.readTree(created).get("conversationId").asLong();

        BlockingQueue<String> heard = new LinkedBlockingQueue<>();
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add("X-Test-User-Id", "2");
        WebSocketSession socket = new StandardWebSocketClient()
                .execute(new TextWebSocketHandler() {
                    @Override
                    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                        heard.add(message.getPayload());
                    }
                }, headers, URI.create("ws://127.0.0.1:" + port + "/ws/chat"))
                .get(5, TimeUnit.SECONDS);

        String sent = mvc.perform(post("/api/v1/chat/conversations/" + conversationId + "/messages")
                        .header("X-Test-User-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"hello\",\"clientMessageId\":\"c1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body").value("hello"))
                .andReturn().getResponse().getContentAsString();
        long messageId = objectMapper.readTree(sent).get("messageId").asLong();

        String live = heard.poll(5, TimeUnit.SECONDS);
        assertThat(live).contains("hello");

        mvc.perform(post("/api/v1/chat/conversations/" + conversationId + "/messages")
                        .header("X-Test-User-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"hello\",\"clientMessageId\":\"c1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.messageId").value(messageId));

        mvc.perform(get("/api/v1/chat/conversations/" + conversationId + "/messages")
                        .header("X-Test-User-Id", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].body").value("hello"));

        mvc.perform(post("/api/v1/chat/conversations/" + conversationId + "/read")
                        .header("X-Test-User-Id", "2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messageId\":" + messageId + "}"))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/chat/presence").param("userIds", "2").header("X-Test-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].online").value(true));

        mvc.perform(get("/api/v1/chat/conversations/" + conversationId + "/messages")
                        .header("X-Test-User-Id", "3"))
                .andExpect(status().isNotFound());

        socket.close();
        JsonNode liveNode = objectMapper.readTree(live);
        assertThat(liveNode.get("conversationId").asLong()).isEqualTo(conversationId);
    }
}
