package com.finflow.notification.notification.persistence;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;
import com.finflow.notification.notification.domain.NotificationPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, Long> {

    List<NotificationPreference> findByCustomerUserId(Long customerUserId);

    List<NotificationPreference> findByCustomerUserIdAndCategory(Long customerUserId, NotificationCategory category);

    Optional<NotificationPreference> findByCustomerUserIdAndChannelAndCategory(
            Long customerUserId, NotificationChannel channel, NotificationCategory category);
}
