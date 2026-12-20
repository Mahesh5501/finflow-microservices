package com.finflow.credit.card.web;

import com.finflow.credit.card.application.CardLimitService;
import com.finflow.credit.card.application.CardService;
import com.finflow.credit.card.application.CardTransactionService;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.domain.Direction;
import com.finflow.credit.card.dto.CardTransactionResponse;
import com.finflow.credit.card.dto.PurchaseRequest;
import com.finflow.credit.dispute.DisputeService;
import com.finflow.credit.idempotency.IdempotencyService;
import com.finflow.credit.security.AuthenticatedUser;
import com.finflow.credit.security.JwksKeyProvider;
import com.finflow.credit.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CardController.class)
@Import(SecurityConfig.class)
class CardControllerWebMvcTest {

    private static final String PURCHASE = """
            {"amount": 1499.00, "merchantName": "Book Store", "merchantCategory": "5942",
             "merchantReference": "ORDER-1001"}
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JwksKeyProvider jwksKeyProvider;
    @MockitoBean
    private CardService cardService;
    @MockitoBean
    private CardLimitService cardLimitService;
    @MockitoBean
    private CardTransactionService transactionService;
    @MockitoBean
    private DisputeService disputeService;
    @MockitoBean
    private IdempotencyService idempotencyService;

    private static RequestPostProcessor user(String... permissions) {
        AuthenticatedUser principal = new AuthenticatedUser(42L, "c@example.com", List.of("CUSTOMER"),
                List.of(permissions), "ACTIVE");
        return authentication(new UsernamePasswordAuthenticationToken(principal, null,
                AuthorityUtils.createAuthorityList(permissions)));
    }

    private static CardTransactionResponse txn(boolean duplicate) {
        return new CardTransactionResponse(11L, 3L, 5L, CardTransactionType.PURCHASE, Direction.DEBIT,
                new BigDecimal("1499.0000"), "INR", "Book Store", "5942", "ORDER-1001", null, null,
                new BigDecimal("1499.0000"), null, Instant.parse("2026-03-01T10:00:00Z"), duplicate);
    }

    @Test
    void anonymousRequestIsRejectedWithProblemJson() throws Exception {
        mvc.perform(post("/api/v1/cards/5/transactions").contentType(MediaType.APPLICATION_JSON).content(PURCHASE))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void readPermissionCannotPostPurchases() throws Exception {
        mvc.perform(post("/api/v1/cards/5/transactions").with(user("cards:read"))
                        .contentType(MediaType.APPLICATION_JSON).content(PURCHASE))
                .andExpect(status().isForbidden());
        verify(transactionService, never()).purchase(any(), any(), any());
    }

    @Test
    void newPurchaseReturns201AndDuplicateReturns200() throws Exception {
        when(transactionService.purchase(eq(5L), any(PurchaseRequest.class), any()))
                .thenReturn(new CardTransactionService.PostingResult(txn(false), true))
                .thenReturn(new CardTransactionService.PostingResult(txn(true), false));

        mvc.perform(post("/api/v1/cards/5/transactions").with(user("cards:write"))
                        .contentType(MediaType.APPLICATION_JSON).content(PURCHASE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(11))
                .andExpect(jsonPath("$.duplicate").value(false));
        mvc.perform(post("/api/v1/cards/5/transactions").with(user("cards:write"))
                        .contentType(MediaType.APPLICATION_JSON).content(PURCHASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));
    }

    @Test
    void invalidPurchaseIsRejectedBeforeReachingTheService() throws Exception {
        String body = """
                {"amount": -5, "merchantName": "", "merchantReference": "~PAYMENT-1"}
                """;
        mvc.perform(post("/api/v1/cards/5/transactions").with(user("cards:write"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verify(transactionService, never()).purchase(any(), any(), any());
    }

    @Test
    void disputeRequiresIdempotencyKey() throws Exception {
        mvc.perform(post("/api/v1/cards/5/transactions/11/disputes").with(user("cards:write"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Item not received\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void pinUnlockRequiresManagePermission() throws Exception {
        mvc.perform(post("/api/v1/cards/5/pin/unlock").with(user("cards:write")))
                .andExpect(status().isForbidden());
    }
}
