package com.finflow.notification.notification.application;

import com.finflow.notification.event.EventEnvelope;
import com.finflow.notification.notification.domain.RecipientContact;
import com.finflow.notification.notification.persistence.RecipientContactRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.Set;

/**
 * Maintains {@code recipient_contacts} from identity events. Email comes from
 * {@code identity.customer.registered}; phone/email/name updates from profile events.
 */
@Service
public class ContactService {

    private static final Logger log = LoggerFactory.getLogger(ContactService.class);

    static final Set<String> CONTACT_EVENT_TYPES = Set.of(
            "identity.customer.registered",
            "identity.profile.updated",
            "identity.customer.profile-updated"
    );

    private final RecipientContactRepository repository;
    private final Clock clock;

    public ContactService(RecipientContactRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void applyIdentityEvent(EventEnvelope envelope) {
        if (!CONTACT_EVENT_TYPES.contains(envelope.eventType())) {
            return;
        }
        Long userId = Optional.ofNullable(envelope.payloadLong("userId")).orElse(envelope.customerUserId());
        if (userId == null) {
            log.debug("Contact event without userId eventId={}", envelope.eventId());
            return;
        }
        String phone = envelope.payloadText("phone");
        if (phone == null) {
            phone = envelope.payloadText("mobileNumber");
        }
        RecipientContact contact = repository.findById(userId)
                .orElseGet(() -> new RecipientContact(userId, clock.instant()));
        contact.update(envelope.payloadText("email"), phone, envelope.payloadText("fullName"), clock.instant());
        repository.save(contact);
        log.debug("Recipient contact upserted userId={} hasEmail={} hasPhone={}",
                userId, contact.hasEmail(), contact.hasPhone());
    }

    @Transactional(readOnly = true)
    public Optional<RecipientContact> find(Long userId) {
        return repository.findById(userId);
    }
}
