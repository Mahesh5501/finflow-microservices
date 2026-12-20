package com.finflow.chat.chat.persistence;

import com.finflow.chat.chat.domain.Membership;
import com.finflow.chat.chat.domain.MembershipId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MembershipRepository extends JpaRepository<Membership, MembershipId> {

    List<Membership> findByIdUserId(Long userId);

    Optional<Membership> findByIdConversationIdAndIdUserId(Long conversationId, Long userId);

    List<Membership> findByIdConversationId(Long conversationId);
}
