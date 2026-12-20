package com.finflow.chat.chat.application;

import com.finflow.chat.chat.domain.ChatMessage;

import java.time.Instant;

public record MessageView(
        Long messageId,
        Long conversationId,
        Long senderUserId,
        String body,
        Instant createdAt
) {
    public static MessageView from(ChatMessage message) {
        return new MessageView(message.getId(), message.getConversationId(), message.getSenderUserId(),
                message.getBody(), message.getCreatedAt());
    }
}
