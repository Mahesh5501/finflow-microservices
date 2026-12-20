package com.finflow.chat.chat.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.chat.chat.application.ChatApplicationService;
import com.finflow.chat.chat.application.ChatHub;
import com.finflow.chat.chat.application.MessageView;
import com.finflow.chat.security.AuthenticatedUser;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    private final ChatApplicationService chat;
    private final ChatHub hub;
    private final ObjectMapper objectMapper;

    public ChatWebSocketHandler(ChatApplicationService chat, ChatHub hub, ObjectMapper objectMapper) {
        this.chat = chat;
        this.hub = hub;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Long userId = userId(session);
        hub.register(userId, session);
        chat.connected(userId);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        Long userId = userId(session);
        chat.connected(userId);
        JsonNode node = objectMapper.readTree(message.getPayload());
        if ("ping".equals(node.path("type").asText())) {
            session.sendMessage(new TextMessage("{\"type\":\"pong\"}"));
            return;
        }
        AuthenticatedUser caller = new AuthenticatedUser(userId, java.util.List.of("chat:read", "chat:write"));
        MessageView saved = chat.send(caller, node.path("conversationId").asLong(),
                node.path("body").asText(), node.path("clientMessageId").asText(null));
        session.sendMessage(new TextMessage(objectMapper.writeValueAsString(java.util.Map.of(
                "type", "ack",
                "messageId", saved.messageId(),
                "conversationId", saved.conversationId()))));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Object userId = session.getAttributes().get("userId");
        if (userId instanceof Long id) {
            hub.unregister(id, session);
        }
    }

    private static Long userId(WebSocketSession session) {
        return (Long) session.getAttributes().get("userId");
    }
}
