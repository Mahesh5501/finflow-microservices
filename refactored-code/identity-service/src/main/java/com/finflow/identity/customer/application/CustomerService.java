package com.finflow.identity.customer.application;

import com.finflow.identity.auth.domain.User;
import com.finflow.identity.auth.persistence.RefreshTokenRepository;
import com.finflow.identity.auth.persistence.UserRepository;
import com.finflow.identity.common.Masking;
import com.finflow.identity.common.pagination.CursorCodec;
import com.finflow.identity.common.pagination.CursorPage;
import com.finflow.identity.customer.domain.CustomerProfile;
import com.finflow.identity.customer.domain.CustomerStatus;
import com.finflow.identity.customer.dto.AddressDto;
import com.finflow.identity.customer.dto.CustomerProfileResponse;
import com.finflow.identity.customer.dto.UpdateCustomerProfileRequest;
import com.finflow.identity.customer.persistence.CustomerProfileRepository;
import com.finflow.identity.exception.ApiException;
import com.finflow.identity.organization.audit.application.AuditService;
import com.finflow.identity.outbox.IdentityEventTypes;
import com.finflow.identity.outbox.OutboxPublisher;
import com.finflow.identity.security.AuthenticatedUser;
import com.finflow.identity.security.SensitiveDataHasher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Customer profile use cases and the customer status lifecycle.
 * Customers touch only their own profile (caller id from the JWT); staff access is permission-gated
 * in the controller ({@code customers:read}, {@code kyc:review}, {@code customers:manage}).
 */
@Slf4j
@Service
public class CustomerService {

    private final CustomerProfileRepository customerProfileRepository;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final SensitiveDataHasher sensitiveDataHasher;
    private final OutboxPublisher outboxPublisher;
    private final AuditService auditService;

    public CustomerService(
            CustomerProfileRepository customerProfileRepository,
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            SensitiveDataHasher sensitiveDataHasher,
            OutboxPublisher outboxPublisher,
            AuditService auditService
    ) {
        this.customerProfileRepository = customerProfileRepository;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.sensitiveDataHasher = sensitiveDataHasher;
        this.outboxPublisher = outboxPublisher;
        this.auditService = auditService;
    }

    /** Called inside the registration transaction: profile (PENDING_KYC) + {@code identity.customer.registered}. */
    @Transactional
    public CustomerProfile createForRegistration(User user, String fullName) {
        String name = fullName == null || fullName.isBlank() ? null : fullName.trim();
        CustomerProfile profile = customerProfileRepository.save(new CustomerProfile(user.getId(), name));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", user.getId());
        payload.put("email", user.getEmail());
        payload.put("fullName", name);
        outboxPublisher.publish(IdentityEventTypes.CUSTOMER_REGISTERED, IdentityEventTypes.AGGREGATE_CUSTOMER,
                String.valueOf(user.getId()), user.getId(), payload);
        return profile;
    }

    @Transactional(readOnly = true)
    public Optional<CustomerStatus> findStatus(Long userId) {
        return customerProfileRepository.findByUserId(userId).map(CustomerProfile::getStatus);
    }

    @Transactional(readOnly = true)
    public CustomerProfileResponse getMine(Long userId) {
        return toResponse(requireProfile(userId), requireUser(userId).getEmail());
    }

    @Transactional(readOnly = true)
    public CustomerProfileResponse getForStaff(Long userId) {
        return toResponse(requireProfile(userId), requireUser(userId).getEmail());
    }

    @Transactional
    public CustomerProfileResponse updateMine(Long userId, UpdateCustomerProfileRequest request) {
        CustomerProfile profile = customerProfileRepository.findByUserIdForUpdate(userId)
                .orElseThrow(CustomerService::profileNotFound);
        AddressDto address = request.address();
        profile.updateDetails(
                request.fullName().trim(),
                request.dateOfBirth(),
                request.phone(),
                address.line1(),
                address.line2(),
                address.city(),
                address.state(),
                address.postalCode(),
                address.country()
        );
        if (request.taxId() != null && !request.taxId().isBlank()) {
            String taxIdHash = sensitiveDataHasher.hash(request.taxId());
            if (customerProfileRepository.existsByTaxIdHashAndUserIdNot(taxIdHash, userId)) {
                throw ApiException.conflict("TAX_ID_ALREADY_REGISTERED", "This tax id is linked to another customer");
            }
            profile.updateTaxId(taxIdHash, SensitiveDataHasher.last4(request.taxId()));
        }
        auditService.record(userId, null, "CUSTOMER_PROFILE_UPDATED", "CUSTOMER", String.valueOf(userId), null);
        return toResponse(profile, requireUser(userId).getEmail());
    }

    @Transactional(readOnly = true)
    public CursorPage<CustomerProfileResponse> list(CustomerStatus status, Integer limit, String cursor) {
        int pageSize = CursorCodec.normalizeLimit(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        PageRequest page = PageRequest.of(0, pageSize + 1);
        List<CustomerProfile> rows = decoded == null
                ? customerProfileRepository.firstPage(status, page)
                : customerProfileRepository.pageAfter(status, decoded.createdAt(), decoded.id(), page);

        Map<Long, String> emails = new HashMap<>();
        userRepository.findAllById(rows.stream().map(CustomerProfile::getUserId).toList())
                .forEach(user -> emails.put(user.getId(), user.getEmail()));
        Function<CustomerProfile, CustomerProfileResponse> mapper = profile -> toResponse(profile, emails.get(profile.getUserId()));
        return CursorPage.of(rows, pageSize, CustomerProfile::getCreatedAt, CustomerProfile::getId, mapper);
    }

    /**
     * Staff-driven lifecycle change. {@code kyc:review} (employees) may activate/suspend/block;
     * closing an account requires {@code customers:manage} (admin). Staff cannot change their own status.
     */
    @Transactional
    public CustomerProfileResponse changeStatus(AuthenticatedUser actor, Long targetUserId, CustomerStatus target, String reason) {
        if (actor.userId().equals(targetUserId)) {
            throw ApiException.forbidden("SELF_STATUS_CHANGE", "Staff cannot change their own customer status");
        }
        if (target == CustomerStatus.CLOSED && !actor.hasPermission("customers:manage")) {
            throw ApiException.forbidden("Closing a customer requires customers:manage");
        }
        CustomerProfile profile = customerProfileRepository.findByUserIdForUpdate(targetUserId)
                .orElseThrow(CustomerService::profileNotFound);
        applyStatusChange(actor.userId(), profile, target, reason);
        return toResponse(profile, requireUser(targetUserId).getEmail());
    }

    /**
     * Shared by manual transitions and KYC approval: validates, audits, emits
     * {@code identity.customer.status-changed} and kills sessions for BLOCKED/CLOSED.
     */
    @Transactional
    public void applyStatusChange(Long actorUserId, CustomerProfile profile, CustomerStatus target, String reason) {
        CustomerStatus previous = profile.transitionTo(target, reason);
        Long userId = profile.getUserId();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", userId);
        payload.put("status", target.name());
        outboxPublisher.publish(IdentityEventTypes.CUSTOMER_STATUS_CHANGED, IdentityEventTypes.AGGREGATE_CUSTOMER,
                String.valueOf(userId), userId, payload);

        if (target.deniesLogin()) {
            refreshTokenRepository.revokeAllForUser(userId);
        }
        auditService.record(actorUserId, null, "CUSTOMER_STATUS_CHANGED", "CUSTOMER", String.valueOf(userId),
                "from=" + previous + ",to=" + target);
        log.info("Customer status changed userId={} from={} to={}", userId, previous, target);
    }

    CustomerProfile requireProfile(Long userId) {
        return customerProfileRepository.findByUserId(userId).orElseThrow(CustomerService::profileNotFound);
    }

    private User requireUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found: " + userId));
    }

    static ApiException profileNotFound() {
        return ApiException.notFound("CUSTOMER_PROFILE_NOT_FOUND", "Customer profile not found");
    }

    static CustomerProfileResponse toResponse(CustomerProfile profile, String email) {
        AddressDto address = profile.getAddressLine1() == null ? null : new AddressDto(
                profile.getAddressLine1(),
                profile.getAddressLine2(),
                profile.getCity(),
                profile.getState(),
                profile.getPostalCode(),
                profile.getCountry()
        );
        return new CustomerProfileResponse(
                profile.getUserId(),
                email,
                profile.getFullName(),
                profile.getDateOfBirth(),
                profile.getPhone(),
                address,
                Masking.fromLast4(profile.getTaxIdLast4()),
                profile.getStatus(),
                profile.getStatusReason(),
                profile.getKycStatus(),
                profile.getCreatedAt(),
                profile.getUpdatedAt()
        );
    }
}
