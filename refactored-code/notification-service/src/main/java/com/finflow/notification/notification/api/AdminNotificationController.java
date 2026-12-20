package com.finflow.notification.notification.api;

import com.finflow.notification.common.CursorPage;
import com.finflow.notification.notification.application.AdminNotificationService;
import com.finflow.notification.notification.domain.NotificationStatus;
import com.finflow.notification.notification.dto.AdminNotificationResponse;
import com.finflow.notification.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/notifications")
@Tag(name = "Admin notifications", description = "Requires admin:all")
public class AdminNotificationController {

    private final AdminNotificationService adminService;

    public AdminNotificationController(AdminNotificationService adminService) {
        this.adminService = adminService;
    }

    @GetMapping
    @Operation(summary = "List notifications by delivery status (default DEAD)")
    public CursorPage<AdminNotificationResponse> list(
            @RequestParam(defaultValue = "DEAD") NotificationStatus status,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String cursor
    ) {
        return adminService.list(status, limit, cursor);
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Re-queue a DEAD notification and attempt delivery immediately")
    public AdminNotificationResponse retry(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id
    ) {
        return adminService.retry(id, user.userId());
    }
}
