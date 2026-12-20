package com.finflow.wallet.limits;

import com.finflow.wallet.common.Money;
import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.ledger.PostingRepository;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.security.WalletProperties;
import com.finflow.wallet.wallet.domain.Direction;
import com.finflow.wallet.wallet.domain.Wallet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * KYC-aware wallet limits. ACTIVE customers get the {@code wallet.limits.active.*} tier; every other
 * {@code customerStatus} (or a missing claim) gets the lower {@code wallet.limits.restricted.*} tier.
 * Must be called while the wallet row is locked so balance / daily usage cannot change underneath.
 */
@Component
public class LimitPolicy {

    public static final String TIER_ACTIVE = "ACTIVE";
    public static final String TIER_RESTRICTED = "RESTRICTED";

    private final WalletProperties.Limits limits;
    private final PostingRepository postingRepository;
    private final ZoneId businessZone;
    private final Clock clock;

    @Autowired
    public LimitPolicy(WalletProperties properties, PostingRepository postingRepository) {
        this(properties, postingRepository, Clock.systemUTC());
    }

    public LimitPolicy(WalletProperties properties, PostingRepository postingRepository, Clock clock) {
        this.limits = properties.getLimits();
        this.postingRepository = postingRepository;
        this.businessZone = ZoneId.of(limits.getBusinessZone());
        this.clock = clock;
    }

    public EffectiveLimits limitsFor(boolean kycActive) {
        WalletProperties.Tier tier = kycActive ? limits.getActive() : limits.getRestricted();
        return new EffectiveLimits(
                kycActive ? TIER_ACTIVE : TIER_RESTRICTED,
                Money.of(tier.getPerTransactionMax()),
                Money.of(tier.getDailyDebitLimit()),
                Money.of(tier.getMaxBalance())
        );
    }

    public static boolean isKycActive(String customerStatus) {
        return AuthenticatedUser.STATUS_ACTIVE.equalsIgnoreCase(customerStatus);
    }

    /** Customer-initiated debit (P2P send, merchant payment, unload). */
    public void checkDebit(Wallet wallet, BigDecimal amount, boolean kycActive) {
        EffectiveLimits l = limitsFor(kycActive);
        BigDecimal value = Money.of(amount);
        checkPerTransaction(l, value);
        BigDecimal used = dailyDebitUsed(wallet.getId());
        if (used.add(value).compareTo(l.dailyDebitLimit()) > 0) {
            throw ApiException.unprocessable("DAILY_LIMIT_EXCEEDED",
                    "Daily debit limit " + l.dailyDebitLimit() + " exceeded (" + l.tier() + " tier). used=" + used);
        }
    }

    /** Customer-initiated credit (top-up, bank load, P2P receive): per-transaction max and max balance. */
    public void checkCredit(Wallet wallet, BigDecimal amount, boolean kycActive) {
        EffectiveLimits l = limitsFor(kycActive);
        BigDecimal value = Money.of(amount);
        checkPerTransaction(l, value);
        checkMaxBalance(wallet, value, l);
    }

    /** Max-balance only (recipient side of a P2P transfer — the sender's per-txn limit already applied). */
    public void checkIncoming(Wallet wallet, BigDecimal amount, boolean kycActive) {
        checkMaxBalance(wallet, Money.of(amount), limitsFor(kycActive));
    }

    public LimitUsage usage(Wallet wallet, boolean kycActive) {
        EffectiveLimits l = limitsFor(kycActive);
        BigDecimal used = dailyDebitUsed(wallet.getId());
        BigDecimal remaining = l.dailyDebitLimit().subtract(used).max(Money.zero());
        return new LimitUsage(l, used, remaining, wallet.getBalance());
    }

    public BigDecimal dailyDebitUsed(Long walletId) {
        Instant startOfDay = LocalDate.now(clock.withZone(businessZone)).atStartOfDay(businessZone).toInstant();
        BigDecimal used = postingRepository.sumSince(walletId, Direction.DEBIT, startOfDay);
        return Money.of(used == null ? BigDecimal.ZERO : used);
    }

    private static void checkPerTransaction(EffectiveLimits l, BigDecimal value) {
        if (value.compareTo(l.perTransactionMax()) > 0) {
            throw ApiException.unprocessable("PER_TRANSACTION_LIMIT_EXCEEDED",
                    "Amount exceeds per-transaction limit " + l.perTransactionMax() + " (" + l.tier() + " tier)");
        }
    }

    private static void checkMaxBalance(Wallet wallet, BigDecimal value, EffectiveLimits l) {
        if (wallet.getBalance().add(value).compareTo(l.maxBalance()) > 0) {
            throw ApiException.unprocessable("MAX_BALANCE_EXCEEDED",
                    "Wallet balance would exceed " + l.maxBalance() + " (" + l.tier() + " tier)");
        }
    }

    public record EffectiveLimits(String tier, BigDecimal perTransactionMax, BigDecimal dailyDebitLimit, BigDecimal maxBalance) {
    }

    public record LimitUsage(EffectiveLimits limits, BigDecimal dailyDebitUsed, BigDecimal dailyDebitRemaining, BigDecimal balance) {
    }
}
