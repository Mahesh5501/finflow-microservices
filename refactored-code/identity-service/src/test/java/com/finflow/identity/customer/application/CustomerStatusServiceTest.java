package com.finflow.identity.customer.application;

import com.finflow.identity.auth.application.AuthService;
import com.finflow.identity.auth.dto.AuthenticationResponse;
import com.finflow.identity.auth.dto.RegisterResponse;
import com.finflow.identity.customer.domain.CustomerStatus;
import com.finflow.identity.customer.domain.KycDocumentType;
import com.finflow.identity.customer.dto.KycSubmissionResponse;
import com.finflow.identity.customer.dto.SubmitKycRequest;
import com.finflow.identity.exception.ApiException;
import com.finflow.identity.outbox.IdentityEventTypes;
import com.finflow.identity.outbox.OutboxEventRepository;
import com.finflow.identity.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Staff-driven status transitions: validation, permissions, session revocation and events. */
@SpringBootTest
@Transactional
class CustomerStatusServiceTest {

    private static final byte[] PDF = "%PDF-1.4\nx\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Autowired
    private AuthService authService;
    @Autowired
    private CustomerService customerService;
    @Autowired
    private KycService kycService;
    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private Long registerVerified(String email) {
        RegisterResponse registered = authService.register(email, "password12", "Status Customer");
        authService.verifyEmail(registered.token());
        return registered.profile().userId();
    }

    private static AuthenticatedUser employee(Long userId) {
        return new AuthenticatedUser(userId, "employee@finflow.test", List.of("BANK_EMPLOYEE"),
                List.of("kyc:review", "customers:read"), List.of(), null);
    }

    private static AuthenticatedUser admin(Long userId) {
        return new AuthenticatedUser(userId, "admin@finflow.test", List.of("ADMIN"),
                List.of("kyc:review", "customers:read", "customers:manage", "admin:all"), List.of(), null);
    }

    private Long activeCustomer(String email, Long reviewerId) {
        Long customerId = registerVerified(email);
        KycSubmissionResponse submission = kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.PAN, "ABCDE1234F"));
        kycService.uploadDocument(customerId, submission.submissionId(), new MockMultipartFile("file", "p.pdf", "application/pdf", PDF));
        kycService.approve(reviewerId, submission.submissionId());
        return customerId;
    }

    @Test
    void employeeCannotActivateWithoutKyc() {
        Long customerId = registerVerified("status-nokyc@finflow.test");
        ApiException ex = assertThrows(ApiException.class,
                () -> customerService.changeStatus(employee(999L), customerId, CustomerStatus.ACTIVE, "manual"));
        assertEquals("KYC_NOT_APPROVED", ex.getCode());
    }

    @Test
    void suspendAndReactivateEmitsStatusEvents() {
        Long reviewerId = registerVerified("status-reviewer@finflow.test");
        Long customerId = activeCustomer("status-suspend@finflow.test", reviewerId);

        assertEquals(CustomerStatus.SUSPENDED,
                customerService.changeStatus(employee(reviewerId), customerId, CustomerStatus.SUSPENDED, "fraud check").status());
        assertEquals(CustomerStatus.ACTIVE,
                customerService.changeStatus(employee(reviewerId), customerId, CustomerStatus.ACTIVE, "cleared").status());

        long statusEvents = outboxEventRepository.findByAggregateIdOrderByIdAsc(String.valueOf(customerId)).stream()
                .filter(event -> event.getEventType().equals(IdentityEventTypes.CUSTOMER_STATUS_CHANGED))
                .count();
        assertEquals(3, statusEvents);
    }

    @Test
    void closingRequiresCustomersManageAndIsTerminal() {
        Long reviewerId = registerVerified("status-close-reviewer@finflow.test");
        Long customerId = activeCustomer("status-close@finflow.test", reviewerId);

        ApiException forbidden = assertThrows(ApiException.class,
                () -> customerService.changeStatus(employee(reviewerId), customerId, CustomerStatus.CLOSED, "request"));
        assertEquals(403, forbidden.getStatus().value());

        customerService.changeStatus(admin(reviewerId), customerId, CustomerStatus.CLOSED, "customer request");
        ApiException terminal = assertThrows(ApiException.class,
                () -> customerService.changeStatus(admin(reviewerId), customerId, CustomerStatus.ACTIVE, "reopen"));
        assertEquals("INVALID_STATUS_TRANSITION", terminal.getCode());
    }

    @Test
    void blockingRevokesSessionsAndDeniesLogin() {
        Long reviewerId = registerVerified("status-block-reviewer@finflow.test");
        Long customerId = activeCustomer("status-block@finflow.test", reviewerId);
        AuthenticationResponse session = authService.login("status-block@finflow.test", "password12");

        customerService.changeStatus(employee(reviewerId), customerId, CustomerStatus.BLOCKED, "chargeback abuse");

        assertThrows(ApiException.class, () -> authService.refresh(session.refreshToken()));
        ApiException login = assertThrows(ApiException.class, () -> authService.login("status-block@finflow.test", "password12"));
        assertEquals("ACCOUNT_BLOCKED", login.getCode());
    }

    @Test
    void staffCannotChangeTheirOwnStatus() {
        Long customerId = registerVerified("status-self@finflow.test");
        ApiException ex = assertThrows(ApiException.class,
                () -> customerService.changeStatus(admin(customerId), customerId, CustomerStatus.BLOCKED, "self"));
        assertEquals("SELF_STATUS_CHANGE", ex.getCode());
        assertTrue(customerService.findStatus(customerId).isPresent());
    }
}
