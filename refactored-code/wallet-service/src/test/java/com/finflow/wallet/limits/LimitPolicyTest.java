package com.finflow.wallet.limits;

import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.ledger.PostingRepository;
import com.finflow.wallet.security.WalletProperties;
import com.finflow.wallet.wallet.domain.Direction;
import com.finflow.wallet.wallet.domain.Wallet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LimitPolicyTest {

    private PostingRepository postings;
    private LimitPolicy policy;

    @BeforeEach
    void setUp() {
        WalletProperties props = new WalletProperties();
        props.getLimits().setBusinessZone("Asia/Kolkata");
        props.getLimits().getActive().setPerTransactionMax(new BigDecimal("1000"));
        props.getLimits().getActive().setDailyDebitLimit(new BigDecimal("2000"));
        props.getLimits().getActive().setMaxBalance(new BigDecimal("5000"));
        props.getLimits().getRestricted().setPerTransactionMax(new BigDecimal("100"));
        props.getLimits().getRestricted().setDailyDebitLimit(new BigDecimal("200"));
        props.getLimits().getRestricted().setMaxBalance(new BigDecimal("500"));
        postings = mock(PostingRepository.class);
        when(postings.sumSince(any(), eq(Direction.DEBIT), any())).thenReturn(BigDecimal.ZERO);
        policy = new LimitPolicy(props, postings, Clock.fixed(Instant.parse("2026-12-18T06:00:00Z"), ZoneOffset.UTC));
    }

    private static Wallet walletWithBalance(String balance) {
        Wallet wallet = Wallet.customer(1L, "INR", "ACTIVE");
        if (new BigDecimal(balance).signum() > 0) {
            wallet.applyPosting(Direction.CREDIT, new BigDecimal(balance));
        }
        return wallet;
    }

    @Test
    void activeTierAllowsUpToPerTransactionMax() {
        assertDoesNotThrow(() -> policy.checkDebit(walletWithBalance("5000"), new BigDecimal("1000"), true));
    }

    @Test
    void perTransactionMaxIsEnforced() {
        ApiException ex = assertThrows(ApiException.class,
                () -> policy.checkDebit(walletWithBalance("5000"), new BigDecimal("1000.01"), true));
        assertEquals("PER_TRANSACTION_LIMIT_EXCEEDED", ex.getCode());
    }

    @Test
    void dailyDebitLimitCountsTodaysDebits() {
        when(postings.sumSince(any(), eq(Direction.DEBIT), any())).thenReturn(new BigDecimal("1500"));
        ApiException ex = assertThrows(ApiException.class,
                () -> policy.checkDebit(walletWithBalance("5000"), new BigDecimal("600"), true));
        assertEquals("DAILY_LIMIT_EXCEEDED", ex.getCode());
        assertDoesNotThrow(() -> policy.checkDebit(walletWithBalance("5000"), new BigDecimal("500"), true));
    }

    @Test
    void maxBalanceIsEnforcedOnCredits() {
        ApiException ex = assertThrows(ApiException.class,
                () -> policy.checkCredit(walletWithBalance("4500"), new BigDecimal("600"), true));
        assertEquals("MAX_BALANCE_EXCEEDED", ex.getCode());
    }

    @Test
    void nonActiveCustomerGetsRestrictedTier() {
        ApiException ex = assertThrows(ApiException.class,
                () -> policy.checkDebit(walletWithBalance("400"), new BigDecimal("150"), false));
        assertEquals("PER_TRANSACTION_LIMIT_EXCEEDED", ex.getCode());

        ApiException balance = assertThrows(ApiException.class,
                () -> policy.checkCredit(walletWithBalance("450"), new BigDecimal("60"), false));
        assertEquals("MAX_BALANCE_EXCEEDED", balance.getCode());
        assertEquals(LimitPolicy.TIER_RESTRICTED, policy.limitsFor(false).tier());
    }

    @Test
    void kycStatusMapping() {
        assertEquals(true, LimitPolicy.isKycActive("ACTIVE"));
        assertEquals(false, LimitPolicy.isKycActive("PENDING_KYC"));
        assertEquals(false, LimitPolicy.isKycActive(null));
    }
}
