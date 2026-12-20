package com.finflow.banking.account.api.dto;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountStatus;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.account.domain.Hold;
import com.finflow.banking.account.domain.HoldStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public final class AccountDtos {

    private AccountDtos() {
    }

    public record OpenAccountRequest(
            @NotNull AccountType type,
            @Pattern(regexp = "^[A-Z]{3}$", message = "currency must be an ISO-4217 code") String currency,
            @Positive Long customerUserId
    ) {
    }

    public record StatusChangeRequest(@NotBlank @Size(max = 255) String reason) {
    }

    public record UpdateLimitsRequest(
            @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal minimumBalance,
            @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal overdraftLimit,
            @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal dailyWithdrawalLimit,
            @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal dailyTransferLimit
    ) {
    }

    public record PlaceHoldRequest(
            @NotNull @DecimalMin(value = "0.0001") @Digits(integer = 15, fraction = 4) BigDecimal amount,
            @NotBlank @Size(max = 255) String reason,
            @Future Instant expiresAt
    ) {
    }

    public record AccountResponse(
            Long id,
            String accountNumber,
            AccountType type,
            String glCode,
            String currency,
            AccountStatus status,
            String statusReason,
            Long customerUserId,
            BigDecimal ledgerBalance,
            BigDecimal availableBalance,
            BigDecimal minimumBalance,
            BigDecimal overdraftLimit,
            BigDecimal dailyWithdrawalLimit,
            BigDecimal dailyTransferLimit,
            Instant createdAt,
            Instant updatedAt,
            Instant closedAt
    ) {
        public static AccountResponse from(Account a) {
            return new AccountResponse(a.getId(), a.getAccountNumber(), a.getType(), a.getGlCode(), a.getCurrency(),
                    a.getStatus(), a.getStatusReason(), a.getCustomerUserId(), a.getLedgerBalance(),
                    a.getAvailableBalance(), a.getMinimumBalance(), a.getOverdraftLimit(),
                    a.getDailyWithdrawalLimit(), a.getDailyTransferLimit(), a.getCreatedAt(), a.getUpdatedAt(),
                    a.getClosedAt());
        }
    }

    public record HoldResponse(
            Long id,
            Long accountId,
            BigDecimal amount,
            String reason,
            HoldStatus status,
            String placedBy,
            String releasedBy,
            Instant expiresAt,
            Instant releasedAt,
            Instant createdAt
    ) {
        public static HoldResponse from(Hold h) {
            return new HoldResponse(h.getId(), h.getAccountId(), h.getAmount(), h.getReason(), h.getStatus(),
                    h.getPlacedBy(), h.getReleasedBy(), h.getExpiresAt(), h.getReleasedAt(), h.getCreatedAt());
        }
    }

    public record AccountLimitsUsage(
            Long accountId,
            String businessDate,
            BigDecimal dailyWithdrawalLimit,
            BigDecimal withdrawnToday,
            BigDecimal dailyTransferLimit,
            BigDecimal transferredToday
    ) {
    }
}
