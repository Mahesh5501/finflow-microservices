package com.finflow.notification.notification.api;

import com.finflow.notification.common.CursorPage;
import com.finflow.notification.notification.application.InboxService;
import com.finflow.notification.notification.application.PreferenceService;
import com.finflow.notification.notification.dto.NotificationResponse;
import com.finflow.notification.notification.dto.PreferencesResponse;
import com.finflow.notification.notification.dto.UnreadCountResponse;
import com.finflow.notification.notification.dto.UpdatePreferencesRequest;
import com.finflow.notification.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Customer inbox and preferences; the user is always the JWT subject, never a client-supplied id. */
@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications", description = "In-app inbox and notification preferences")
public class NotificationController {

    private final InboxService inboxService;
    private final PreferenceService preferenceService;

    public NotificationController(InboxService inboxService, PreferenceService preferenceService) {
        this.inboxService = inboxService;
        this.preferenceService = preferenceService;
    }

    @GetMapping
    @Operation(summary = "List in-app notifications (cursor pagination, newest first)")
    public CursorPage<NotificationResponse> list(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(defaultValue = "false") boolean unread,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String cursor
    ) {
        return inboxService.list(user.userId(), unread, limit, cursor);
    }

    @GetMapping("/unread-count")
    @Operation(summary = "Count unread in-app notifications")
    public UnreadCountResponse unreadCount(@AuthenticationPrincipal AuthenticatedUser user) {
        return inboxService.unreadCount(user.userId());
    }

    @PostMapping("/{id}/read")
    @Operation(summary = "Mark one in-app notification as read")
    public NotificationResponse markRead(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id
    ) {
        return inboxService.markRead(id, user.userId());
    }

    @PostMapping("/read-all")
    @Operation(summary = "Mark all in-app notifications as read")
    public UnreadCountResponse markAllRead(@AuthenticationPrincipal AuthenticatedUser user) {
        return inboxService.markAllRead(user.userId());
    }

    @GetMapping("/preferences")
    @Operation(summary = "Get channel x category preferences (SECURITY and TRANSACTION are mandatory)")
    public PreferencesResponse preferences(@AuthenticationPrincipal AuthenticatedUser user) {
        return preferenceService.get(user.userId());
    }

    @PutMapping("/preferences")
    @Operation(summary = "Update channel x category preferences")
    public PreferencesResponse updatePreferences(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdatePreferencesRequest request
    ) {
        return preferenceService.update(user.userId(), request.preferences());
    }
}
