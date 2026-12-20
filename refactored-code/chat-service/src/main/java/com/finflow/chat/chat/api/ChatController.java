package com.finflow.chat.chat.api;

import com.finflow.chat.chat.application.ChatApplicationService;
import com.finflow.chat.chat.application.ChatApplicationService.ConversationSummary;
import com.finflow.chat.chat.application.ChatApplicationService.PresenceView;
import com.finflow.chat.chat.application.MessageView;
import com.finflow.chat.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ChatApplicationService chat;

    public ChatController(ChatApplicationService chat) {
        this.chat = chat;
    }

    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('chat:write') or hasAuthority('admin:all')")
    public ConversationSummary open(@AuthenticationPrincipal AuthenticatedUser user,
                                    @Valid @RequestBody OpenConversationRequest request) {
        return chat.openDirect(user, request.peerUserId());
    }

    @GetMapping("/conversations")
    @PreAuthorize("hasAuthority('chat:read') or hasAuthority('admin:all')")
    public List<ConversationSummary> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return chat.list(user);
    }

    @GetMapping("/conversations/{conversationId}/messages")
    @PreAuthorize("hasAuthority('chat:read') or hasAuthority('admin:all')")
    public List<MessageView> messages(@AuthenticationPrincipal AuthenticatedUser user,
                                      @PathVariable Long conversationId,
                                      @RequestParam(required = false) Long afterId) {
        return chat.history(user, conversationId, afterId);
    }

    @PostMapping("/conversations/{conversationId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('chat:write') or hasAuthority('admin:all')")
    public MessageView send(@AuthenticationPrincipal AuthenticatedUser user,
                            @PathVariable Long conversationId,
                            @Valid @RequestBody SendMessageRequest request) {
        return chat.send(user, conversationId, request.body(), request.clientMessageId());
    }

    @PostMapping("/conversations/{conversationId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('chat:write') or hasAuthority('admin:all')")
    public void read(@AuthenticationPrincipal AuthenticatedUser user,
                     @PathVariable Long conversationId,
                     @Valid @RequestBody ReadRequest request) {
        chat.markRead(user, conversationId, request.messageId());
    }

    @GetMapping("/presence")
    @PreAuthorize("hasAuthority('chat:read') or hasAuthority('admin:all')")
    public List<PresenceView> presence(@AuthenticationPrincipal AuthenticatedUser user,
                                       @RequestParam List<Long> userIds) {
        return chat.presence(user, userIds);
    }

    public record OpenConversationRequest(@NotNull @Positive Long peerUserId) {
    }

    public record SendMessageRequest(@NotBlank @Size(max = 4000) String body, @Size(max = 64) String clientMessageId) {
    }

    public record ReadRequest(@NotNull @Positive Long messageId) {
    }
}
