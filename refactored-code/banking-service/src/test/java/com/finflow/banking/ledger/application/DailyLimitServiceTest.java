package com.finflow.banking.ledger.application;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalStatus;
import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.ledger.persistence.LedgerPostingRepository;
import com.finflow.banking.support.TestAccounts;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DailyLimitServiceTest {

    private final LedgerPostingRepository postings = mock(LedgerPostingRepository.class);

    private DailyLimitService serviceAt(String instant) {
        BankingProperties properties = new BankingProperties(ZoneId.of("Asia/Kolkata"), "INR",
                new BankingProperties.Product(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("50000"), new BigDecimal("200000")),
                new BankingProperties.Product(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("50000"), new BigDecimal("200000")),
                new BigDecimal("2000"), new BigDecimal("200000"), 366, 5000, List.of("ACTIVE"), List.of("BLOCKED"),
                new BankingProperties.External(30, "FAIL", false));
        return new DailyLimitService(postings, properties, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    @Test
    void businessDayFollowsAsiaKolkataNotUtc() {
        // 19:00 UTC on the 17th is 00:30 IST on the 18th.
        DailyLimitService.BusinessDay day = serviceAt("2026-12-17T19:00:00Z").currentBusinessDay();

        assertThat(day.date()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(day.start()).isEqualTo(Instant.parse("2026-12-17T18:30:00Z"));
        assertThat(day.end()).isEqualTo(Instant.parse("2026-12-18T18:30:00Z"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void transferBucketCoversInternalExternalAndWalletLoads() {
        DailyLimitService service = serviceAt("2026-12-18T06:00:00Z");
        when(postings.sumAmount(eq(10L), eq(Direction.DEBIT), any(), eq(JournalStatus.POSTED), any(), any()))
                .thenReturn(new BigDecimal("150000"));

        assertThat(service.usedToday(10L, LimitCategory.TRANSFER)).isEqualByComparingTo("150000");

        ArgumentCaptor<Collection<JournalType>> types = ArgumentCaptor.forClass(Collection.class);
        verify(postings).sumAmount(eq(10L), eq(Direction.DEBIT), types.capture(), eq(JournalStatus.POSTED),
                eq(Instant.parse("2026-12-17T18:30:00Z")), eq(Instant.parse("2026-12-18T18:30:00Z")));
        assertThat(types.getValue()).containsExactlyInAnyOrder(JournalType.INTERNAL_TRANSFER,
                JournalType.EXTERNAL_TRANSFER, JournalType.WALLET_LOAD);
    }

    @Test
    void limitBoundaryIsInclusive() {
        DailyLimitService service = serviceAt("2026-12-18T06:00:00Z");
        Account account = TestAccounts.customer(10L, AccountType.SAVINGS, 1L, "0", "0");
        when(postings.sumAmount(eq(10L), any(), any(), any(), any(), any())).thenReturn(new BigDecimal("49999.5"));

        assertThatCode(() -> service.assertWithinLimit(account, LimitCategory.WITHDRAWAL, new BigDecimal("0.5")))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> service.assertWithinLimit(account, LimitCategory.WITHDRAWAL, new BigDecimal("0.5001")))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("DAILY_LIMIT_EXCEEDED");
    }

    @Test
    void noneCategoryNeverQueries() {
        DailyLimitService service = serviceAt("2026-12-18T06:00:00Z");
        Account account = TestAccounts.customer(10L, AccountType.SAVINGS, 1L, "0", "0");

        service.assertWithinLimit(account, LimitCategory.NONE, new BigDecimal("999999999"));
        verifyNoInteractions(postings);
    }
}
