package com.finflow.identity.customer.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.identity.auth.application.AuthService;
import com.finflow.identity.auth.dto.AuthenticationResponse;
import com.finflow.identity.auth.dto.RegisterResponse;
import com.finflow.identity.customer.domain.CustomerStatus;
import com.finflow.identity.customer.domain.KycDocumentType;
import com.finflow.identity.customer.domain.KycStatus;
import com.finflow.identity.customer.domain.KycSubmissionStatus;
import com.finflow.identity.customer.dto.CustomerProfileResponse;
import com.finflow.identity.customer.dto.KycDocumentResponse;
import com.finflow.identity.customer.dto.KycSubmissionResponse;
import com.finflow.identity.customer.dto.SubmitKycRequest;
import com.finflow.identity.exception.ApiException;
import com.finflow.identity.organization.audit.persistence.AuditLogRepository;
import com.finflow.identity.outbox.IdentityEventTypes;
import com.finflow.identity.outbox.OutboxEvent;
import com.finflow.identity.outbox.OutboxEventRepository;
import com.finflow.identity.rbac.application.RoleService;
import com.finflow.identity.rbac.domain.PlatformRole;
import com.finflow.identity.security.ratelimit.RateLimitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** KYC submit → upload → employee review → approve/reject, with outbox events and audit. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class KycWorkflowTest {

    private static final byte[] PDF = "%PDF-1.4\nsimulated kyc document\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Autowired
    private AuthService authService;
    @Autowired
    private RoleService roleService;
    @Autowired
    private KycService kycService;
    @Autowired
    private CustomerService customerService;
    @Autowired
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private AuditLogRepository auditLogRepository;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private RateLimitService rateLimitService;

    @BeforeEach
    void allowQuota() {
        when(rateLimitService.tryConsume(anyString())).thenReturn(true);
    }

    private Long registerVerified(String email) {
        RegisterResponse registered = authService.register(email, "password12", "Kyc Customer");
        authService.verifyEmail(registered.token());
        return registered.profile().userId();
    }

    private Long employee(String email) {
        Long userId = registerVerified(email);
        roleService.ensureRole(userId, PlatformRole.BANK_EMPLOYEE);
        return userId;
    }

    private KycSubmissionResponse submitWithDocument(Long customerId) {
        KycSubmissionResponse submission = kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.PAN, "abcde1234f"));
        kycService.uploadDocument(customerId, submission.submissionId(),
                new MockMultipartFile("file", "pan.pdf", "application/pdf", PDF));
        return submission;
    }

    private List<String> eventTypes(Long userId) {
        return outboxEventRepository.findByAggregateIdOrderByIdAsc(String.valueOf(userId)).stream()
                .map(OutboxEvent::getEventType)
                .toList();
    }

    @Test
    void registrationCreatesPendingKycProfileAndRegisteredEvent() throws Exception {
        Long customerId = registerVerified("kyc-register@finflow.test");

        CustomerProfileResponse profile = customerService.getMine(customerId);
        assertEquals(CustomerStatus.PENDING_KYC, profile.status());
        assertEquals(KycStatus.NOT_SUBMITTED, profile.kycStatus());
        assertEquals(List.of(IdentityEventTypes.CUSTOMER_REGISTERED), eventTypes(customerId));

        JsonNode envelope = objectMapper.readTree(
                outboxEventRepository.findByAggregateIdOrderByIdAsc(String.valueOf(customerId)).getFirst().getPayload());
        assertEquals("identity.customer.registered", envelope.get("eventType").asText());
        assertEquals(1, envelope.get("version").asInt());
        assertEquals("identity-service", envelope.get("source").asText());
        assertEquals("CUSTOMER", envelope.get("aggregateType").asText());
        assertEquals(customerId.longValue(), envelope.get("customerUserId").asLong());
        assertEquals("Kyc Customer", envelope.get("payload").get("fullName").asText());
    }

    @Test
    void submitStoresOnlyHashAndLast4OfTheDocumentNumber() {
        Long customerId = registerVerified("kyc-submit@finflow.test");

        KycSubmissionResponse submission = kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.PAN, "ABCDE1234F"));

        assertEquals("******234F", submission.documentNumberMasked());
        assertEquals(KycSubmissionStatus.SUBMITTED, submission.status());
        assertEquals(KycStatus.PENDING_REVIEW, customerService.getMine(customerId).kycStatus());
        assertTrue(eventTypes(customerId).contains(IdentityEventTypes.KYC_SUBMITTED));
        assertTrue(auditLogRepository.findAll().stream()
                .noneMatch(entry -> entry.getDetails() != null && entry.getDetails().contains("ABCDE1234F")));
        assertTrue(outboxEventRepository.findAll().stream().noneMatch(event -> event.getPayload().contains("ABCDE1234F")));
    }

    @Test
    void invalidDocumentNumberAndDuplicatePendingSubmissionAreRejected() {
        Long customerId = registerVerified("kyc-invalid@finflow.test");

        ApiException invalid = assertThrows(ApiException.class,
                () -> kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.AADHAAR, "1234")));
        assertEquals("INVALID_DOCUMENT_NUMBER", invalid.getCode());

        kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.PASSPORT, "K1234567"));
        ApiException duplicate = assertThrows(ApiException.class,
                () -> kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.PASSPORT, "K1234567")));
        assertEquals("KYC_ALREADY_PENDING", duplicate.getCode());
    }

    @Test
    void uploadValidatesTypeAndMagicBytesAndRecordsChecksum() {
        Long customerId = registerVerified("kyc-upload@finflow.test");
        KycSubmissionResponse submission = kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.PAN, "ABCDE1234F"));

        KycDocumentResponse document = kycService.uploadDocument(customerId, submission.submissionId(),
                new MockMultipartFile("file", "pan.pdf", "application/pdf", PDF));
        assertEquals(64, document.sha256().length());
        assertEquals(PDF.length, document.sizeBytes());

        ApiException wrongType = assertThrows(ApiException.class, () -> kycService.uploadDocument(customerId,
                submission.submissionId(), new MockMultipartFile("file", "x.txt", "text/plain", "hello".getBytes())));
        assertEquals("DOCUMENT_TYPE_NOT_ALLOWED", wrongType.getCode());

        ApiException spoofed = assertThrows(ApiException.class, () -> kycService.uploadDocument(customerId,
                submission.submissionId(), new MockMultipartFile("file", "fake.pdf", "application/pdf", "not a pdf".getBytes())));
        assertEquals("DOCUMENT_CONTENT_MISMATCH", spoofed.getCode());

        Long otherCustomer = registerVerified("kyc-upload-other@finflow.test");
        ApiException notOwner = assertThrows(ApiException.class, () -> kycService.uploadDocument(otherCustomer,
                submission.submissionId(), new MockMultipartFile("file", "pan.pdf", "application/pdf", PDF)));
        assertEquals("KYC_SUBMISSION_NOT_FOUND", notOwner.getCode());
    }

    @Test
    void approvalActivatesCustomerAndEmitsEvents() {
        Long customerId = registerVerified("kyc-approve@finflow.test");
        Long reviewerId = employee("kyc-reviewer@finflow.test");
        KycSubmissionResponse submission = submitWithDocument(customerId);

        assertTrue(kycService.reviewQueue(20, null).items().stream()
                .anyMatch(item -> item.submissionId().equals(submission.submissionId())));

        KycSubmissionResponse approved = kycService.approve(reviewerId, submission.submissionId());

        assertEquals(KycSubmissionStatus.APPROVED, approved.status());
        assertEquals(reviewerId, approved.reviewedBy());
        CustomerProfileResponse profile = customerService.getMine(customerId);
        assertEquals(CustomerStatus.ACTIVE, profile.status());
        assertEquals(KycStatus.APPROVED, profile.kycStatus());
        assertEquals(List.of(
                IdentityEventTypes.CUSTOMER_REGISTERED,
                IdentityEventTypes.KYC_SUBMITTED,
                IdentityEventTypes.KYC_APPROVED,
                IdentityEventTypes.CUSTOMER_STATUS_CHANGED), eventTypes(customerId));
        assertFalse(auditLogRepository.findByActionOrderByIdAsc("KYC_APPROVED").isEmpty());
        assertFalse(auditLogRepository.findByActionOrderByIdAsc("CUSTOMER_STATUS_CHANGED").isEmpty());
        assertTrue(kycService.reviewQueue(20, null).items().stream()
                .noneMatch(item -> item.submissionId().equals(submission.submissionId())));

        AuthenticationResponse login = authService.login("kyc-approve@finflow.test", "password12");
        assertEquals("ACTIVE", login.customerStatus());
    }

    @Test
    void approvalRequiresADocumentAndCannotBeRepeatedOrSelfReviewed() {
        Long customerId = registerVerified("kyc-rules@finflow.test");
        Long reviewerId = employee("kyc-rules-reviewer@finflow.test");
        KycSubmissionResponse submission = kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.PAN, "ABCDE1234F"));

        ApiException noDocument = assertThrows(ApiException.class, () -> kycService.approve(reviewerId, submission.submissionId()));
        assertEquals("KYC_DOCUMENT_REQUIRED", noDocument.getCode());

        kycService.uploadDocument(customerId, submission.submissionId(), new MockMultipartFile("file", "pan.pdf", "application/pdf", PDF));
        ApiException selfReview = assertThrows(ApiException.class, () -> kycService.approve(customerId, submission.submissionId()));
        assertEquals("KYC_SELF_REVIEW", selfReview.getCode());

        kycService.approve(reviewerId, submission.submissionId());
        ApiException twice = assertThrows(ApiException.class, () -> kycService.approve(reviewerId, submission.submissionId()));
        assertEquals("KYC_ALREADY_REVIEWED", twice.getCode());
    }

    @Test
    void rejectionKeepsCustomerPendingAndAllowsResubmission() {
        Long customerId = registerVerified("kyc-reject@finflow.test");
        Long reviewerId = employee("kyc-reject-reviewer@finflow.test");
        KycSubmissionResponse submission = submitWithDocument(customerId);

        KycSubmissionResponse rejected = kycService.reject(reviewerId, submission.submissionId(), "Document unreadable");

        assertEquals(KycSubmissionStatus.REJECTED, rejected.status());
        assertEquals("Document unreadable", rejected.rejectionReason());
        CustomerProfileResponse profile = customerService.getMine(customerId);
        assertEquals(CustomerStatus.PENDING_KYC, profile.status());
        assertEquals(KycStatus.REJECTED, profile.kycStatus());
        assertTrue(eventTypes(customerId).contains(IdentityEventTypes.KYC_REJECTED));
        assertFalse(eventTypes(customerId).contains(IdentityEventTypes.CUSTOMER_STATUS_CHANGED));

        KycSubmissionResponse resubmitted = kycService.submit(customerId, new SubmitKycRequest(KycDocumentType.PASSPORT, "K1234567"));
        assertEquals(KycSubmissionStatus.SUBMITTED, resubmitted.status());
        assertNull(resubmitted.reviewedBy());
    }

    @Test
    void reviewQueueRequiresKycReviewPermission() throws Exception {
        Long customerId = registerVerified("kyc-http-customer@finflow.test");
        employee("kyc-http-employee@finflow.test");

        String customerToken = authService.login("kyc-http-customer@finflow.test", "password12").accessToken();
        mvc.perform(get("/api/v1/kyc/reviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("code").value("FORBIDDEN"));

        String employeeToken = authService.login("kyc-http-employee@finflow.test", "password12").accessToken();
        mvc.perform(get("/api/v1/kyc/reviews").param("limit", "5").header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("hasMore").isBoolean());
        mvc.perform(get("/api/v1/customers/" + customerId).header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("status").value("PENDING_KYC"));
        mvc.perform(get("/api/v1/customers/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("userId").value(customerId));
    }
}
