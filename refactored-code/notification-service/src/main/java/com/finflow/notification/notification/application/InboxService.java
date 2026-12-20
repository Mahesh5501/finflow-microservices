package com.finflow.notification.notification.application;

import com.finflow.notification.common.CursorCodec;
import com.finflow.notification.common.CursorPage;
import com.finflow.notification.exception.ApiException;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.dto.NotificationResponse;
import com.finflow.notification.notification.dto.UnreadCountResponse;
import com.finflow.notification.notification.persistence.NotificationRecordRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/** In-app inbox for the authenticated user (IN_APP channel rows only). */
@Service
public class InboxService {

    public static final int MAX_LIMIT = 100;

    private final NotificationRecordRepository repository;
    private final Clock clock;

    public InboxService(NotificationRecordRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public CursorPage<NotificationResponse> list(Long userId, boolean unreadOnly, int limit, String cursor) {
        int size = clampLimit(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        PageRequest page = PageRequest.of(0, size + 1);
        List<NotificationRecord> rows = decoded == null
                ? repository.findInboxFirstPage(userId, NotificationChannel.IN_APP, unreadOnly, page)
                : repository.findInboxAfter(userId, NotificationChannel.IN_APP, unreadOnly,
                        decoded.createdAt(), decoded.id(), page);
        return toPage(rows, size, NotificationResponse::from);
    }

    @Transactional(readOnly = true)
    public UnreadCountResponse unreadCount(Long userId) {
        return new UnreadCountResponse(
                repository.countByCustomerUserIdAndChannelAndReadAtIsNull(userId, NotificationChannel.IN_APP));
    }

    @Transactional
    public NotificationResponse markRead(Long notificationId, Long userId) {
        NotificationRecord record = repository
                .findByIdAndCustomerUserIdAndChannel(notificationId, userId, NotificationChannel.IN_APP)
                .orElseThrow(() -> ApiException.notFound("NOTIFICATION_NOT_FOUND", "Notification not found"));
        record.markRead(clock.instant());
        return NotificationResponse.from(repository.save(record));
    }

    @Transactional
    public UnreadCountResponse markAllRead(Long userId) {
        repository.markAllRead(userId, NotificationChannel.IN_APP, clock.instant());
        return new UnreadCountResponse(0);
    }

    static int clampLimit(int limit) {
        if (limit < 1) {
            return 20;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    static <T> CursorPage<T> toPage(
            List<NotificationRecord> rows,
            int size,
            java.util.function.Function<NotificationRecord, T> mapper
    ) {
        boolean hasMore = rows.size() > size;
        List<NotificationRecord> pageRows = hasMore ? rows.subList(0, size) : rows;
        String nextCursor = null;
        if (hasMore) {
            NotificationRecord last = pageRows.get(pageRows.size() - 1);
            nextCursor = CursorCodec.encode(last.getCreatedAt(), last.getId());
        }
        return new CursorPage<>(pageRows.stream().map(mapper).toList(), nextCursor, hasMore);
    }
}
