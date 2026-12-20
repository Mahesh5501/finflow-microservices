package com.finflow.banking.transaction.api;

import com.finflow.banking.common.BankingException;
import com.finflow.banking.idempotency.IdempotentResult;
import com.finflow.banking.ledger.domain.Channel;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalStatus;
import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.security.JwksKeyProvider;
import com.finflow.banking.security.SecurityConfig;
import com.finflow.banking.support.TestAccounts;
import com.finflow.banking.transaction.api.dto.TransactionDtos.TransactionResponse;
import com.finflow.banking.transaction.application.TransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TransactionController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class TransactionControllerWebMvcTest {

    private static final String DEPOSIT_BODY = """
            {"accountNumber":"501234567893","amount":2500.50,"narrative":"salary"}
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TransactionService transactionService;

    @MockitoBean
    private JwksKeyProvider jwksKeyProvider;

    private static RequestPostProcessor as(AuthenticatedUser user) {
        return authentication(new UsernamePasswordAuthenticationToken(user, null,
                AuthorityUtils.createAuthorityList(user.permissions().toArray(String[]::new))));
    }

    private static TransactionResponse response() {
        return new TransactionResponse("txn-1", JournalType.DEPOSIT, JournalStatus.POSTED,
                Channel.SELF_SERVICE_SIMULATED, true, new BigDecimal("2500.5000"), "INR", "DEP-ABC", "salary", 10L,
                "********7893", Direction.CREDIT, new BigDecimal("2500.5000"), new BigDecimal("2500.5000"), null,
                Instant.parse("2026-12-18T06:00:00Z"));
    }

    @Test
    void unauthenticatedRequestGets401Problem() throws Exception {
        mvc.perform(post("/api/v1/transactions/deposits").contentType(MediaType.APPLICATION_JSON).content(DEPOSIT_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void missingIdempotencyKeyIs400() throws Exception {
        mvc.perform(post("/api/v1/transactions/deposits").with(as(TestAccounts.customerUser(42)))
                        .contentType(MediaType.APPLICATION_JSON).content(DEPOSIT_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Type", "application/problem+json"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        verify(transactionService, never()).deposit(any(), any(), any());
    }

    @Test
    void depositReturns201WithReplayHeader() throws Exception {
        when(transactionService.deposit(any(), eq("key-1"), any()))
                .thenReturn(new IdempotentResult<>(201, response(), false));

        mvc.perform(post("/api/v1/transactions/deposits").with(as(TestAccounts.customerUser(42)))
                        .header("Idempotency-Key", "key-1")
                        .header("X-Correlation-Id", "corr-123")
                        .contentType(MediaType.APPLICATION_JSON).content(DEPOSIT_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "false"))
                .andExpect(header().string("X-Correlation-Id", "corr-123"))
                .andExpect(jsonPath("$.transactionId").value("txn-1"))
                .andExpect(jsonPath("$.simulated").value(true))
                .andExpect(jsonPath("$.accountNumberMasked").value("********7893"));
    }

    @Test
    void replayedResponseIsFlagged() throws Exception {
        when(transactionService.deposit(any(), eq("key-1"), any()))
                .thenReturn(new IdempotentResult<>(201, response(), true));

        mvc.perform(post("/api/v1/transactions/deposits").with(as(TestAccounts.customerUser(42)))
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(DEPOSIT_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"));
    }

    @Test
    void invalidBodyIsValidationProblem() throws Exception {
        mvc.perform(post("/api/v1/transactions/deposits").with(as(TestAccounts.customerUser(42)))
                        .header("Idempotency-Key", "key-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountNumber\":\"123\",\"amount\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void businessErrorIsMappedToProblem() throws Exception {
        when(transactionService.withdraw(any(), eq("key-3"), any()))
                .thenThrow(BankingException.unprocessable("INSUFFICIENT_FUNDS", "Insufficient available balance"));

        mvc.perform(post("/api/v1/transactions/withdrawals").with(as(TestAccounts.customerUser(42)))
                        .header("Idempotency-Key", "key-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountNumber\":\"501234567893\",\"amount\":100}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.status").value(422));
    }

    @Test
    void reversalRequiresAccountsManage() throws Exception {
        mvc.perform(post("/api/v1/transactions/txn-1/reversal").with(as(TestAccounts.customerUser(42)))
                        .header("Idempotency-Key", "key-4")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"duplicate\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(transactionService, never()).reverse(any(), any(), any(), any());
    }
}
