package com.finflow.notification.notification.persistence;

import com.finflow.notification.notification.domain.RecipientContact;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecipientContactRepository extends JpaRepository<RecipientContact, Long> {
}
