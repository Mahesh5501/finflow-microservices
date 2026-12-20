package com.finflow.wallet.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/**
 * Binds {@code wallet.*} service settings from configuration (no defaults in code).
 */
@Validated
@ConfigurationProperties(prefix = "wallet")
public class WalletProperties {

    @NotBlank
    private String defaultCurrency;

    @Valid
    private final Topup topup = new Topup();

    @Valid
    private final Security security = new Security();

    @Valid
    private final Limits limits = new Limits();

    @Valid
    private final Saga saga = new Saga();

    public String getDefaultCurrency() {
        return defaultCurrency;
    }

    public void setDefaultCurrency(String defaultCurrency) {
        this.defaultCurrency = defaultCurrency;
    }

    public Topup getTopup() {
        return topup;
    }

    public Security getSecurity() {
        return security;
    }

    public Limits getLimits() {
        return limits;
    }

    public Saga getSaga() {
        return saga;
    }

    public static class Topup {

        @NotBlank
        private String provider;

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }
    }

    public static class Security {

        @NotBlank
        private String readPermission;

        @NotBlank
        private String writePermission;

        @NotBlank
        private String managePermission;

        @NotBlank
        private String merchantPermission;

        public String getReadPermission() {
            return readPermission;
        }

        public void setReadPermission(String readPermission) {
            this.readPermission = readPermission;
        }

        public String getWritePermission() {
            return writePermission;
        }

        public void setWritePermission(String writePermission) {
            this.writePermission = writePermission;
        }

        public String getManagePermission() {
            return managePermission;
        }

        public void setManagePermission(String managePermission) {
            this.managePermission = managePermission;
        }

        public String getMerchantPermission() {
            return merchantPermission;
        }

        public void setMerchantPermission(String merchantPermission) {
            this.merchantPermission = merchantPermission;
        }
    }

    public static class Limits {

        @Valid
        private final Tier active = new Tier();

        @Valid
        private final Tier restricted = new Tier();

        @NotBlank
        private String businessZone;

        public Tier getActive() {
            return active;
        }

        public Tier getRestricted() {
            return restricted;
        }

        public String getBusinessZone() {
            return businessZone;
        }

        public void setBusinessZone(String businessZone) {
            this.businessZone = businessZone;
        }
    }

    public static class Tier {

        @NotNull
        @Positive
        private BigDecimal perTransactionMax;

        @NotNull
        @Positive
        private BigDecimal dailyDebitLimit;

        @NotNull
        @Positive
        private BigDecimal maxBalance;

        public BigDecimal getPerTransactionMax() {
            return perTransactionMax;
        }

        public void setPerTransactionMax(BigDecimal perTransactionMax) {
            this.perTransactionMax = perTransactionMax;
        }

        public BigDecimal getDailyDebitLimit() {
            return dailyDebitLimit;
        }

        public void setDailyDebitLimit(BigDecimal dailyDebitLimit) {
            this.dailyDebitLimit = dailyDebitLimit;
        }

        public BigDecimal getMaxBalance() {
            return maxBalance;
        }

        public void setMaxBalance(BigDecimal maxBalance) {
            this.maxBalance = maxBalance;
        }
    }

    public static class Saga {

        @Positive
        private long timeoutMinutes = 5;

        public long getTimeoutMinutes() {
            return timeoutMinutes;
        }

        public void setTimeoutMinutes(long timeoutMinutes) {
            this.timeoutMinutes = timeoutMinutes;
        }
    }
}
