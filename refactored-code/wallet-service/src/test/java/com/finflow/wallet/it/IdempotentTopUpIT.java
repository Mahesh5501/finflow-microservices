package com.finflow.wallet.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.wallet.ledger.PostingRepository;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.support.TestUsers;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.dto.WalletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Duplicate Idempotency-Key top-ups (sequential and concurrent) move money exactly once. */
@Testcontainers(disabledWithoutDocker = true)
class IdempotentTopUpIT extends AbstractContainersIT {

    private static final String BODY = """
            {"amount": 125.50, "paymentMethod": "UPI", "paymentReference": "pg-idem-1"}
            """;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private WalletService walletService;
    @Autowired
    private PostingRepository postingRepository;
    @Autowired
    private ObjectMapper objectMapper;

    private AuthenticatedUser newUser() {
        return TestUsers.customer(800_000L + ThreadLocalRandom.current().nextLong(1_000_000L));
    }

    @Test
    void sequentialDuplicateIsReplayed() throws Exception {
        AuthenticatedUser user = newUser();
        WalletResponse wallet = walletService.createWallet(user, "INR");
        String key = UUID.randomUUID().toString();

        MvcResult first = mockMvc.perform(post("/api/v1/wallets/{id}/top-ups", wallet.walletId())
                        .with(authentication(TestUsers.token(user)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(false))
                .andReturn();

        MvcResult second = mockMvc.perform(post("/api/v1/wallets/{id}/top-ups", wallet.walletId())
                        .with(authentication(TestUsers.token(user)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(true))
                .andReturn();

        JsonNode a = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode b = objectMapper.readTree(second.getResponse().getContentAsString());
        assertEquals(a.get("transactionId").asLong(), b.get("transactionId").asLong());
        assertEquals(0, new BigDecimal("125.50").compareTo(walletService.getWallet(wallet.walletId(), user).balance()));
        assertEquals(1, postingRepository.findFirstPage(wallet.walletId(), PageRequest.of(0, 10)).size());
    }

    @Test
    void sameKeyDifferentBodyIsRejected() throws Exception {
        AuthenticatedUser user = newUser();
        WalletResponse wallet = walletService.createWallet(user, "INR");
        String key = UUID.randomUUID().toString();
        mockMvc.perform(post("/api/v1/wallets/{id}/top-ups", wallet.walletId())
                        .with(authentication(TestUsers.token(user)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/wallets/{id}/top-ups", wallet.walletId())
                        .with(authentication(TestUsers.token(user)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("125.50", "999.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void missingKeyIsRejected() throws Exception {
        AuthenticatedUser user = newUser();
        WalletResponse wallet = walletService.createWallet(user, "INR");
        mockMvc.perform(post("/api/v1/wallets/{id}/top-ups", wallet.walletId())
                        .with(authentication(TestUsers.token(user)))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void concurrentDuplicatesApplyOnce() throws Exception {
        AuthenticatedUser user = newUser();
        WalletResponse wallet = walletService.createWallet(user, "INR");
        String key = UUID.randomUUID().toString();
        int parallel = 6;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(parallel);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < parallel; i++) {
            Callable<Integer> call = () -> {
                start.await();
                return mockMvc.perform(post("/api/v1/wallets/{id}/top-ups", wallet.walletId())
                                .with(authentication(TestUsers.token(user)))
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON).content(BODY))
                        .andReturn().getResponse().getStatus();
            };
            results.add(pool.submit(call));
        }
        start.countDown();
        for (Future<Integer> f : results) {
            int code = f.get();
            assertTrue(code == 201 || code == 409, "unexpected status " + code);
        }
        pool.shutdown();

        assertEquals(0, new BigDecimal("125.50").compareTo(walletService.getWallet(wallet.walletId(), user).balance()));
        assertEquals(1, postingRepository.findFirstPage(wallet.walletId(), PageRequest.of(0, 10)).size());
    }
}
