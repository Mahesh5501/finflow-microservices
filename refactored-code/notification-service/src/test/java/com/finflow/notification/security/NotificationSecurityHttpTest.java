package com.finflow.notification.security;

import com.finflow.notification.notification.application.EventIngestionService;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.persistence.NotificationRecordRepository;
import com.finflow.notification.support.TestEvents;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MVC + security filter chain (no live JWKS; authentication injected).
 */
@SpringBootTest
@AutoConfigureMockMvc
class NotificationSecurityHttpTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private EventIngestionService ingestionService;

    @Autowired
    private NotificationRecordRepository notifications;

    @Test
    void unauthenticatedInboxIsUnauthorizedProblem() throws Exception {
        mvc.perform(get("/api/v1/notifications").header("X-Correlation-Id", "test-cid-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Correlation-Id", "test-cid-1"))
                .andExpect(jsonPath("code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("status").value(401))
                .andExpect(jsonPath("correlationId").value("test-cid-1"));
    }

    @Test
    void missingReadPermissionIsForbidden() throws Exception {
        mvc.perform(get("/api/v1/notifications").with(authentication(auth(1L, "notifications:write"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("code").value("FORBIDDEN"));
    }

    @Test
    void ownerCanListCountAndMarkRead() throws Exception {
        Long id = createInApp(701L);

        mvc.perform(get("/api/v1/notifications").param("limit", "10")
                        .with(authentication(auth(701L, "notifications:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items[0].id").value(id))
                .andExpect(jsonPath("hasMore").value(false));

        mvc.perform(get("/api/v1/notifications/unread-count")
                        .with(authentication(auth(701L, "notifications:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("unreadCount").value(1));

        mvc.perform(post("/api/v1/notifications/" + id + "/read")
                        .with(authentication(auth(701L, "notifications:write"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("unread").value(false));

        mvc.perform(get("/api/v1/notifications").param("unread", "true")
                        .with(authentication(auth(701L, "notifications:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items").isEmpty());
    }

    @Test
    void cursorPaginationWalksPages() throws Exception {
        createInApp(702L);
        createInApp(702L);
        createInApp(702L);

        String body = mvc.perform(get("/api/v1/notifications").param("limit", "2")
                        .with(authentication(auth(702L, "notifications:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items.length()").value(2))
                .andExpect(jsonPath("hasMore").value(true))
                .andReturn().getResponse().getContentAsString();
        String cursor = com.jayway.jsonpath.JsonPath.read(body, "$.nextCursor");

        mvc.perform(get("/api/v1/notifications").param("limit", "2").param("cursor", cursor)
                        .with(authentication(auth(702L, "notifications:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items.length()").value(1))
                .andExpect(jsonPath("hasMore").value(false));
    }

    @Test
    void otherUserCannotReadForeignNotification() throws Exception {
        Long id = createInApp(703L);

        mvc.perform(post("/api/v1/notifications/" + id + "/read")
                        .with(authentication(auth(99L, "notifications:write"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("code").value("NOTIFICATION_NOT_FOUND"));
    }

    @Test
    void readAllClearsUnread() throws Exception {
        createInApp(704L);
        createInApp(704L);

        mvc.perform(post("/api/v1/notifications/read-all")
                        .with(authentication(auth(704L, "notifications:write"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("unreadCount").value(0));

        mvc.perform(get("/api/v1/notifications/unread-count")
                        .with(authentication(auth(704L, "notifications:read"))))
                .andExpect(jsonPath("unreadCount").value(0));
    }

    @Test
    void preferencesRejectDisablingMandatoryAlerts() throws Exception {
        mvc.perform(put("/api/v1/notifications/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferences\":[{\"channel\":\"SMS\",\"category\":\"TRANSACTION\",\"enabled\":false}]}")
                        .with(authentication(auth(705L, "notifications:write"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("code").value("MANDATORY_ALERT"));

        mvc.perform(put("/api/v1/notifications/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferences\":[{\"channel\":\"EMAIL\",\"category\":\"ORDER\",\"enabled\":false}]}")
                        .with(authentication(auth(705L, "notifications:write"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferences[?(@.channel=='EMAIL' && @.category=='ORDER')].enabled")
                        .value(false));
    }

    @Test
    void adminEndpointsRequireAdminAll() throws Exception {
        mvc.perform(get("/api/v1/admin/notifications")
                        .with(authentication(auth(1L, "notifications:read", "notifications:write"))))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/admin/notifications").param("status", "DEAD")
                        .with(authentication(auth(1L, "admin:all"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items").isArray());

        Long inAppId = createInApp(706L);
        mvc.perform(post("/api/v1/admin/notifications/" + inAppId + "/retry")
                        .with(authentication(auth(1L, "admin:all"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("code").value("NOTIFICATION_NOT_DEAD"));
    }

    private Long createInApp(long userId) {
        String eventId = UUID.randomUUID().toString();
        ingestionService.ingest(TestEvents.transactionPosted(eventId, userId), "banking.events");
        return notifications.findByEventId(eventId).stream()
                .filter(n -> n.getChannel() == NotificationChannel.IN_APP)
                .map(NotificationRecord::getId)
                .findFirst()
                .orElseThrow();
    }

    private static UsernamePasswordAuthenticationToken auth(Long userId, String... permissions) {
        var principal = new AuthenticatedUser(userId, "u" + userId + "@test.local", List.of(), List.of(permissions));
        return new UsernamePasswordAuthenticationToken(
                principal,
                null,
                AuthorityUtils.createAuthorityList(permissions)
        );
    }
}
