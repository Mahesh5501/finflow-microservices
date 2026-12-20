package com.finflow.credit.customer;

import com.finflow.credit.common.ApiException;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.security.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Gates credit applications on customer status / KYC. The local projection (identity.events) wins over the JWT
 * {@code customerStatus} claim because it reflects changes made after the token was issued.
 */
@Service
public class CustomerGate {

    public record CustomerSnapshot(String status, String kycStatus, boolean kycVerified) {
    }

    private static final Set<String> KYC_VERIFIED_CLAIMS = Set.of("KYC_VERIFIED", "VERIFIED", "KYC_APPROVED");

    private final CustomerStatusRepository repository;
    private final Set<String> blockedStatuses;

    public CustomerGate(CustomerStatusRepository repository, CreditProperties properties) {
        this.repository = repository;
        this.blockedStatuses = properties.blockedCustomerStatuses().stream()
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Transactional(readOnly = true)
    public CustomerSnapshot snapshot(AuthenticatedUser user) {
        Optional<CustomerStatus> local = repository.findById(user.userId());
        String status = local.map(CustomerStatus::getStatus).orElse(user.customerStatus());
        String kyc = local.map(CustomerStatus::getKycStatus).orElse(CustomerStatus.KYC_NONE);
        boolean verified = CustomerStatus.KYC_APPROVED.equals(kyc)
                || (local.isEmpty() && status != null && KYC_VERIFIED_CLAIMS.contains(status.toUpperCase(Locale.ROOT)));
        return new CustomerSnapshot(status, kyc, verified);
    }

    /** Throws 422 when the customer may not apply for credit; returns the snapshot otherwise. */
    @Transactional(readOnly = true)
    public CustomerSnapshot requireEligible(AuthenticatedUser user) {
        if (user.userId() == null) {
            throw ApiException.forbidden("Customer context required");
        }
        CustomerSnapshot snapshot = snapshot(user);
        if (snapshot.status() != null && blockedStatuses.contains(snapshot.status().toUpperCase(Locale.ROOT))) {
            throw ApiException.unprocessable("CUSTOMER_NOT_ELIGIBLE", "Customer status does not allow credit applications");
        }
        if (CustomerStatus.KYC_REJECTED.equals(snapshot.kycStatus())) {
            throw ApiException.unprocessable("KYC_REJECTED", "KYC was rejected; credit applications are not allowed");
        }
        return snapshot;
    }
}
