package com.finflow.chat.chat.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.chat.chat.domain.ChatMessage;
import com.finflow.chat.chat.domain.Conversation;
import com.finflow.chat.chat.domain.Membership;
import com.finflow.chat.chat.persistence.ConversationRepository;
import com.finflow.chat.chat.persistence.MembershipRepository;
import com.finflow.chat.chat.persistence.MessageRepository;
import com.finflow.chat.common.ApiException;
import com.finflow.chat.security.AuthenticatedUser;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;

@Service
public class ChatApplicationService {

    private final ConversationRepository conversations;
    private final MembershipRepository memberships;
    private final MessageRepository messages;
    private final ChatHub hub;
    private final PresenceStore presence;
    private final ChatEventPublisher publisher;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ChatApplicationService(ConversationRepository conversations, MembershipRepository memberships,
                                  MessageRepository messages, ChatHub hub, PresenceStore presence,
                                  ChatEventPublisher publisher, ObjectMapper objectMapper, Clock clock) {
        this.conversations = conversations;
        this.memberships = memberships;
        this.messages = messages;
        this.hub = hub;
        this.presence = presence;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public ConversationSummary openDirect(AuthenticatedUser caller, long peerUserId) {
        requireWrite(caller);
        if (peerUserId <= 0 || peerUserId == caller.userId()) {
            throw ApiException.badRequest("INVALID_PEER", "Choose a different person");
        }
        String key = directKey(caller.userId(), peerUserId);
        Conversation conversation = conversations.findByDirectKey(key).orElseGet(() -> createDirect(key, caller.userId(), peerUserId));
        return summary(conversation, caller.userId());
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> list(AuthenticatedUser caller) {
        requireRead(caller);
        return memberships.findByIdUserId(caller.userId()).stream()
                .map(membership -> conversations.findById(membership.getId().getConversationId()).orElseThrow())
                .sorted(Comparator.comparing(Conversation::getUpdatedAt).reversed())
                .map(conversation -> summary(conversation, caller.userId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MessageView> history(AuthenticatedUser caller, Long conversationId, Long afterId) {
        requireRead(caller);
        requireMember(conversationId, caller.userId());
        long cursor = afterId == null ? 0L : afterId;
        return messages.findTop50ByConversationIdAndIdGreaterThanOrderByIdAsc(conversationId, cursor).stream()
                .map(MessageView::from)
                .toList();
    }

    @Transactional
    public MessageView send(AuthenticatedUser caller, Long conversationId, String body, String clientMessageId) {
        requireWrite(caller);
        requireMember(conversationId, caller.userId());
        String text = body == null ? "" : body.trim();
        if (text.isEmpty() || text.length() > 4000) {
            throw ApiException.badRequest("INVALID_MESSAGE", "Message must be 1 to 4000 characters");
        }
        String clientId = clientMessageId == null || clientMessageId.isBlank() ? null : clientMessageId.trim();
        if (clientId != null) {
            var existing = messages.findBySenderUserIdAndClientMessageId(caller.userId(), clientId);
            if (existing.isPresent()) {
                return MessageView.from(existing.get());
            }
        }
        Conversation conversation = conversations.findById(conversationId)
                .orElseThrow(() -> ApiException.notFound("CONVERSATION_NOT_FOUND", "Conversation not found"));
        ChatMessage saved = messages.saveAndFlush(new ChatMessage(conversationId, caller.userId(), clientId, text, clock.instant()));
        conversation.touch(clock.instant());
        MessageView view = MessageView.from(saved);
        List<Long> recipients = memberships.findByIdConversationId(conversationId).stream()
                .map(member -> member.getId().getUserId())
                .filter(userId -> !userId.equals(caller.userId()))
                .toList();
        afterCommit(() -> deliver(view, recipients));
        return view;
    }

    @Transactional
    public void markRead(AuthenticatedUser caller, Long conversationId, Long messageId) {
        requireWrite(caller);
        Membership membership = requireMember(conversationId, caller.userId());
        ChatMessage message = messages.findById(messageId)
                .filter(found -> found.getConversationId().equals(conversationId))
                .orElseThrow(() -> ApiException.notFound("MESSAGE_NOT_FOUND", "Message not found"));
        membership.markRead(message.getId());
    }

    public List<PresenceView> presence(AuthenticatedUser caller, List<Long> userIds) {
        requireRead(caller);
        if (userIds == null || userIds.isEmpty() || userIds.size() > 50) {
            throw ApiException.badRequest("INVALID_PRESENCE_QUERY", "Ask for 1 to 50 user ids");
        }
        return userIds.stream().distinct().map(userId -> new PresenceView(userId, presence.online(userId))).toList();
    }

    public void connected(Long userId) {
        presence.markOnline(userId);
    }

    private void deliver(MessageView view, List<Long> recipients) {
        try {
            String json = objectMapper.writeValueAsString(java.util.Map.of(
                    "type", "message",
                    "messageId", view.messageId(),
                    "conversationId", view.conversationId(),
                    "senderUserId", view.senderUserId(),
                    "body", view.body(),
                    "createdAt", view.createdAt().toString()));
            for (Long recipient : recipients) {
                hub.push(recipient, json);
            }
        } catch (Exception ignored) {
            // History remains available over REST if a socket write fails.
        }
        publisher.publish(view, recipients);
    }

    private Conversation createDirect(String key, long left, long right) {
        try {
            Conversation conversation = conversations.saveAndFlush(new Conversation(key, clock.instant()));
            memberships.save(new Membership(conversation.getId(), left));
            memberships.save(new Membership(conversation.getId(), right));
            return conversation;
        } catch (DataIntegrityViolationException ex) {
            return conversations.findByDirectKey(key)
                    .orElseThrow(() -> ApiException.badRequest("CONVERSATION_CONFLICT", "Could not open the conversation"));
        }
    }

    private ConversationSummary summary(Conversation conversation, Long userId) {
        Membership membership = memberships.findByIdConversationIdAndIdUserId(conversation.getId(), userId).orElseThrow();
        Long peer = memberships.findByIdConversationId(conversation.getId()).stream()
                .map(member -> member.getId().getUserId())
                .filter(id -> !id.equals(userId))
                .findFirst()
                .orElse(userId);
        return new ConversationSummary(conversation.getId(), peer, membership.getLastReadMessageId(), conversation.getUpdatedAt());
    }

    private Membership requireMember(Long conversationId, Long userId) {
        return memberships.findByIdConversationIdAndIdUserId(conversationId, userId)
                .orElseThrow(() -> ApiException.notFound("CONVERSATION_NOT_FOUND", "Conversation not found"));
    }

    private static void requireRead(AuthenticatedUser caller) {
        if (!caller.has("chat:read")) {
            throw ApiException.notFound("CONVERSATION_NOT_FOUND", "Conversation not found");
        }
    }

    private static void requireWrite(AuthenticatedUser caller) {
        if (!caller.has("chat:write")) {
            throw ApiException.notFound("CONVERSATION_NOT_FOUND", "Conversation not found");
        }
    }

    static String directKey(long left, long right) {
        long low = Math.min(left, right);
        long high = Math.max(left, right);
        return low + ":" + high;
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    public record ConversationSummary(Long conversationId, Long peerUserId, Long lastReadMessageId, java.time.Instant updatedAt) {
    }

    public record PresenceView(Long userId, boolean online) {
    }
}
