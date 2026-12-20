package com.finflow.credit.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.util.List;

@ConfigurationProperties(prefix = "finflow.lending")
public record CreditProperties(
        @DefaultValue("Asia/Kolkata") String zone,
        @DefaultValue("INR") String currency,
        @DefaultValue Card card,
        @DefaultValue Billing billing,
        @DefaultValue Loan loan,
        @DefaultValue Banking banking,
        @DefaultValue({"BLOCKED", "SUSPENDED", "DISABLED", "CLOSED"}) List<String> blockedCustomerStatuses
) {

    public record Card(
            @DefaultValue("412345") String bin,
            @DefaultValue("") String panHmacKey,
            @DefaultValue("3") int maxPinAttempts,
            @DefaultValue("5") int validityYears,
            @DefaultValue("120") int disputeWindowDays,
            @DefaultValue("1000000") BigDecimal maxCreditLimit
    ) {
    }

    public record Billing(
            @DefaultValue("20") int dueDays,
            @DefaultValue("0.05") BigDecimal minimumDuePercent,
            @DefaultValue("200") BigDecimal minimumDueFloor
    ) {
    }

    public record Loan(
            @DefaultValue("650") int minScore,
            @DefaultValue("0.50") BigDecimal maxFoir,
            @DefaultValue("0.02") BigDecimal overduePenaltyRate,
            @DefaultValue("6") int minTenureMonths,
            @DefaultValue("84") int maxTenureMonths,
            @DefaultValue("10000") BigDecimal minPrincipal,
            @DefaultValue("2500000") BigDecimal maxPrincipal
    ) {
    }

    public record Banking(
            @DefaultValue("5") int retryAfterMinutes,
            @DefaultValue("10") int maxPublishAttempts
    ) {
    }
}
