package com.finflow.banking.internal;

import com.finflow.banking.account.application.AccountNumberGenerator;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.account.persistence.AccountRepository;
import com.finflow.banking.security.JwksKeyProvider;
import com.finflow.banking.security.SecurityConfig;
import com.finflow.banking.support.TestAccounts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = InternalAccountController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class InternalAccountControllerWebMvcTest {

    private static final String NUMBER = "5012345678" + "9" + AccountNumberGenerator.luhnCheckDigit("50123456789");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AccountRepository accounts;

    @MockitoBean
    private JwksKeyProvider jwksKeyProvider;

    private static Account account() {
        Account account = TestAccounts.customer(10L, AccountType.SAVINGS, 42L, "1000", "0");
        ReflectionTestUtils.setField(account, "accountNumber", NUMBER);
        return account;
    }

    @Test
    void rejectsMissingOrWrongInternalToken() throws Exception {
        mvc.perform(get("/internal/v1/accounts/{n}/owner", NUMBER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_INTERNAL_TOKEN"));
        mvc.perform(get("/internal/v1/accounts/{n}/owner", NUMBER).header("X-Internal-Token", "wrong"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsOwnerWithMaskedNumber() throws Exception {
        when(accounts.findByAccountNumber(NUMBER)).thenReturn(Optional.of(account()));

        mvc.perform(get("/internal/v1/accounts/{n}/owner", NUMBER).header("X-Internal-Token", "test-internal-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerUserId").value(42))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.accountNumberMasked").value("********" + NUMBER.substring(8)));
    }

    @Test
    void verifyOwnershipByAccountId() throws Exception {
        when(accounts.findById(10L)).thenReturn(Optional.of(account()));

        mvc.perform(post("/internal/v1/accounts/verify-ownership").header("X-Internal-Token", "test-internal-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"10\",\"customerUserId\":7}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owned").value(false))
                .andExpect(jsonPath("$.active").value(false));
    }
}
