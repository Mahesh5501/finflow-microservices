package com.finflow.banking.ledger.application;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.common.Money;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalStatus;
import com.finflow.banking.ledger.persistence.LedgerPostingRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Daily limits from POSTED debit postings in the current business day (Asia/Kolkata by default).
 * Must be called after the account row is locked so concurrent debits on the same account serialize.
 */
@Service
public class DailyLimitService {

    private final LedgerPostingRepository postings;
    private final BankingProperties properties;
    private final Clock clock;

    public DailyLimitService(LedgerPostingRepository postings, BankingProperties properties, Clock clock) {
        this.postings = postings;
        this.properties = properties;
        this.clock = clock;
    }

    public record BusinessDay(LocalDate date, Instant start, Instant end) {
    }

    public BusinessDay currentBusinessDay() {
        ZoneId zone = properties.businessZone();
        LocalDate today = LocalDate.now(clock.withZone(zone));
        return new BusinessDay(today, today.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant());
    }

    public BigDecimal usedToday(Long accountId, LimitCategory category) {
        if (category == LimitCategory.NONE) {
            return Money.ZERO;
        }
        BusinessDay day = currentBusinessDay();
        BigDecimal used = postings.sumAmount(accountId, Direction.DEBIT, category.journalTypes(), JournalStatus.POSTED,
                day.start(), day.end());
        return Money.of(used);
    }

    public BigDecimal limitFor(Account account, LimitCategory category) {
        return switch (category) {
            case WITHDRAWAL -> account.getDailyWithdrawalLimit();
            case TRANSFER -> account.getDailyTransferLimit();
            case NONE -> null;
        };
    }

    public void assertWithinLimit(Account account, LimitCategory category, BigDecimal amount) {
        BigDecimal limit = limitFor(account, category);
        if (limit == null) {
            return;
        }
        BigDecimal used = usedToday(account.getId(), category);
        if (used.add(amount).compareTo(limit) > 0) {
            throw BankingException.unprocessable("DAILY_LIMIT_EXCEEDED",
                    "Daily " + category.name().toLowerCase() + " limit exceeded (remaining "
                            + Money.of(limit.subtract(used).max(BigDecimal.ZERO)).toPlainString() + ")");
        }
    }
}
