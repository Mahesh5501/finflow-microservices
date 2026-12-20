package com.finflow.notification.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Binds {@code notification.*} settings (no silent Java defaults for security labels).
 */
@Validated
@ConfigurationProperties(prefix = "notification")
public class NotificationProperties {

    @NotBlank
    private String readPermission;

    @NotBlank
    private String writePermission;

    @NotBlank
    private String adminPermission;

    @NotBlank
    private String consumerName = "notification-service";

    @Min(1)
    private int maxDeliveryAttempts = 5;

    @Min(1)
    private long retryBackoffSeconds = 30;

    @Min(1)
    private long maxBackoffSeconds = 1800;

    @Min(1)
    private long claimLeaseSeconds = 60;

    @Min(1)
    private int retryBatchSize = 50;

    @Valid
    private final Email email = new Email();

    @Valid
    private final Sms sms = new Sms();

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

    public String getAdminPermission() {
        return adminPermission;
    }

    public void setAdminPermission(String adminPermission) {
        this.adminPermission = adminPermission;
    }

    public String getConsumerName() {
        return consumerName;
    }

    public void setConsumerName(String consumerName) {
        this.consumerName = consumerName;
    }

    public int getMaxDeliveryAttempts() {
        return maxDeliveryAttempts;
    }

    public void setMaxDeliveryAttempts(int maxDeliveryAttempts) {
        this.maxDeliveryAttempts = maxDeliveryAttempts;
    }

    public long getRetryBackoffSeconds() {
        return retryBackoffSeconds;
    }

    public void setRetryBackoffSeconds(long retryBackoffSeconds) {
        this.retryBackoffSeconds = retryBackoffSeconds;
    }

    public long getMaxBackoffSeconds() {
        return maxBackoffSeconds;
    }

    public void setMaxBackoffSeconds(long maxBackoffSeconds) {
        this.maxBackoffSeconds = maxBackoffSeconds;
    }

    public long getClaimLeaseSeconds() {
        return claimLeaseSeconds;
    }

    public void setClaimLeaseSeconds(long claimLeaseSeconds) {
        this.claimLeaseSeconds = claimLeaseSeconds;
    }

    public int getRetryBatchSize() {
        return retryBatchSize;
    }

    public void setRetryBatchSize(int retryBatchSize) {
        this.retryBatchSize = retryBatchSize;
    }

    public Email getEmail() {
        return email;
    }

    public Sms getSms() {
        return sms;
    }

    public static class Email {

        private boolean enabled = true;

        private String from = "no-reply@finflow.local";

        private boolean forceFail;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getFrom() {
            return from;
        }

        public void setFrom(String from) {
            this.from = from;
        }

        public boolean isForceFail() {
            return forceFail;
        }

        public void setForceFail(boolean forceFail) {
            this.forceFail = forceFail;
        }
    }

    public static class Sms {

        private boolean enabled = true;

        private boolean forceFail;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isForceFail() {
            return forceFail;
        }

        public void setForceFail(boolean forceFail) {
            this.forceFail = forceFail;
        }
    }
}
