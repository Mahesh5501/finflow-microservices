package com.finflow.notification.notification.application;

import com.finflow.notification.common.CursorCodec;
import com.finflow.notification.common.CursorPage;
import com.finflow.notification.exception.ApiException;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.NotificationStatus;
import com.finflow.notification.notification.dto.AdminNotificationResponse;
import com.finflow.notification.notification.persistence.NotificationRecordRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;

/** Operator view of notifications by status and manual retry of DEAD rows. */
@Service
public class AdminNotificationService {

    private final NotificationRecordRepository repository;
    private final NotificationDispatcher dispatcher;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public AdminNotificationService(
            NotificationRecordRepository repository,
            NotificationDispatcher dispatcher,
            AuditService auditService,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.repository = repository;
        this.dispatcher = dispatcher;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public CursorPage<AdminNotificationResponse> list(NotificationStatus status, int limit, String cursor) {
        int size = InboxService.clampLimit(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        PageRequest page = PageRequest.of(0, size + 1);
        List<NotificationRecord> rows = decoded == null
                ? repository.findByStatusFirstPage(status, page)
                : repository.findByStatusAfter(status, decoded.createdAt(), decoded.id(), page);
        return InboxService.toPage(rows, size, AdminNotificationResponse::from);
    }

    public AdminNotificationResponse retry(Long notificationId, Long actorUserId) {
        transactionTemplate.executeWithoutResult(tx -> {
            NotificationRecord record = repository.findById(notificationId)
                    .orElseThrow(() -> ApiException.notFound("NOTIFICATION_NOT_FOUND", "Notification not found"));
            if (record.getStatus() != NotificationStatus.DEAD) {
                throw ApiException.conflict("NOTIFICATION_NOT_DEAD",
                        "Only DEAD notifications can be retried (current status " + record.getStatus() + ")");
            }
            record.resetForRetry(clock.instant());
            repository.save(record);
            auditService.record(actorUserId, "NOTIFICATION_RETRY", "notification:" + notificationId, "REQUEUED");
        });
        dispatcher.dispatchQuietly(notificationId);
        return repository.findById(notificationId)
                .map(AdminNotificationResponse::from)
                .orElseThrow(() -> ApiException.notFound("NOTIFICATION_NOT_FOUND", "Notification not found"));
    }
}
