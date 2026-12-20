package com.finflow.notification.notification.persistence;

import com.finflow.notification.notification.domain.SmsOutboxEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SmsOutboxRepository extends JpaRepository<SmsOutboxEntry, Long> {

    List<SmsOutboxEntry> findByNotificationId(Long notificationId);
}
