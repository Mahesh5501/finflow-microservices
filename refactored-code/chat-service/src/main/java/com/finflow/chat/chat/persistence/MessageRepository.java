package com.finflow.chat.chat.persistence;

import com.finflow.chat.chat.domain.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MessageRepository extends JpaRepository<ChatMessage, Long> {

    Optional<ChatMessage> findBySenderUserIdAndClientMessageId(Long senderUserId, String clientMessageId);

    List<ChatMessage> findTop50ByConversationIdAndIdGreaterThanOrderByIdAsc(Long conversationId, Long afterId);
}
