package com.finflow.chat.chat.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "conversation_members")
public class Membership {

    @EmbeddedId
    private MembershipId id;

    @Column(name = "last_read_message_id")
    private Long lastReadMessageId;

    protected Membership() {
    }

    public Membership(Long conversationId, Long userId) {
        this.id = new MembershipId(conversationId, userId);
    }

    public MembershipId getId() {
        return id;
    }

    public Long getLastReadMessageId() {
        return lastReadMessageId;
    }

    public void markRead(Long messageId) {
        if (messageId == null) {
            return;
        }
        if (lastReadMessageId == null || messageId > lastReadMessageId) {
            this.lastReadMessageId = messageId;
        }
    }
}
