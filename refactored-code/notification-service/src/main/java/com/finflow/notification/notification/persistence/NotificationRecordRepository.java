package com.finflow.notification.notification.persistence;

import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationRecord;
import com.finflow.notification.notification.domain.NotificationStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface NotificationRecordRepository extends JpaRepository<NotificationRecord, Long> {

    boolean existsByDedupeKey(String dedupeKey);

    List<NotificationRecord> findByEventId(String eventId);

    Optional<NotificationRecord> findByIdAndCustomerUserIdAndChannel(
            Long id, Long customerUserId, NotificationChannel channel);

    long countByCustomerUserIdAndChannelAndReadAtIsNull(Long customerUserId, NotificationChannel channel);

    @Query("""
            select n from NotificationRecord n
            where n.customerUserId = :userId
              and n.channel = :channel
              and (:unreadOnly = false or n.readAt is null)
            order by n.createdAt desc, n.id desc
            """)
    List<NotificationRecord> findInboxFirstPage(
            @Param("userId") Long userId,
            @Param("channel") NotificationChannel channel,
            @Param("unreadOnly") boolean unreadOnly,
            Pageable pageable
    );

    @Query("""
            select n from NotificationRecord n
            where n.customerUserId = :userId
              and n.channel = :channel
              and (:unreadOnly = false or n.readAt is null)
              and (n.createdAt < :cursorAt or (n.createdAt = :cursorAt and n.id < :cursorId))
            order by n.createdAt desc, n.id desc
            """)
    List<NotificationRecord> findInboxAfter(
            @Param("userId") Long userId,
            @Param("channel") NotificationChannel channel,
            @Param("unreadOnly") boolean unreadOnly,
            @Param("cursorAt") Instant cursorAt,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    @Query("""
            select n from NotificationRecord n
            where n.status = :status
            order by n.createdAt desc, n.id desc
            """)
    List<NotificationRecord> findByStatusFirstPage(@Param("status") NotificationStatus status, Pageable pageable);

    @Query("""
            select n from NotificationRecord n
            where n.status = :status
              and (n.createdAt < :cursorAt or (n.createdAt = :cursorAt and n.id < :cursorId))
            order by n.createdAt desc, n.id desc
            """)
    List<NotificationRecord> findByStatusAfter(
            @Param("status") NotificationStatus status,
            @Param("cursorAt") Instant cursorAt,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    @Query("""
            select n.id from NotificationRecord n
            where n.status in :statuses
              and n.nextAttemptAt is not null
              and n.nextAttemptAt <= :now
            order by n.nextAttemptAt asc
            """)
    List<Long> findDueIds(
            @Param("statuses") Collection<NotificationStatus> statuses,
            @Param("now") Instant now,
            Pageable pageable
    );

    @Modifying
    @Query("""
            update NotificationRecord n
            set n.readAt = :now, n.updatedAt = :now, n.version = n.version + 1
            where n.customerUserId = :userId
              and n.channel = :channel
              and n.readAt is null
            """)
    int markAllRead(
            @Param("userId") Long userId,
            @Param("channel") NotificationChannel channel,
            @Param("now") Instant now
    );
}
