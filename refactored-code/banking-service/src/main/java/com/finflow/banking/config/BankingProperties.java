package com.finflow.banking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.List;

@ConfigurationProperties(prefix = "finflow.banking")
public record BankingProperties(
        @DefaultValue("Asia/Kolkata") ZoneId businessZone,
        @DefaultValue("INR") String defaultCurrency,
        @DefaultValue Product savings,
        @DefaultValue Product current,
        @DefaultValue("2000") BigDecimal lowBalanceThreshold,
        @DefaultValue("200000") BigDecimal selfDepositMax,
        @DefaultValue("366") int maxStatementDays,
        @DefaultValue("5000") int maxStatementRows,
        @DefaultValue({"ACTIVE", "KYC_VERIFIED", "VERIFIED", "KYC_APPROVED"}) List<String> accountOpeningAllowedStatuses,
        @DefaultValue({"BLOCKED", "SUSPENDED", "DISABLED"}) List<String> blockedCustomerStatuses,
        @DefaultValue External external
) {

    public record Product(
            @DefaultValue("0") BigDecimal minimumBalance,
            @DefaultValue("0") BigDecimal overdraftLimit,
            @DefaultValue("50000") BigDecimal dailyWithdrawalLimit,
            @DefaultValue("200000") BigDecimal dailyTransferLimit
    ) {
    }

    public record External(
            @DefaultValue("30") long settleDelaySeconds,
            @DefaultValue("FAIL") String failingBankCode,
            @DefaultValue("true") boolean schedulerEnabled
    ) {
    }

    public boolean isBlockedStatus(String status) {
        return status != null && blockedCustomerStatuses.stream().anyMatch(s -> s.equalsIgnoreCase(status));
    }

    public boolean isOpeningAllowedStatus(String status) {
        return status != null && accountOpeningAllowedStatuses.stream().anyMatch(s -> s.equalsIgnoreCase(status));
    }
}
