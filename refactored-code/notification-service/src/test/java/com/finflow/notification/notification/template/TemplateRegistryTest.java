package com.finflow.notification.notification.template;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TemplateRegistryTest {

    private static final List<String> CUSTOMER_FACING = List.of(
            "identity.customer.registered", "identity.kyc.submitted", "identity.kyc.approved",
            "identity.kyc.rejected", "identity.customer.status-changed",
            "banking.account.opened", "banking.account.status-changed", "banking.transaction.posted",
            "banking.transaction.reversed", "banking.low-balance",
            "credit.card.application-submitted", "credit.card.application-approved",
            "credit.card.application-rejected", "credit.card.issued", "credit.card.activated",
            "credit.card.blocked", "credit.card.pin-changed", "credit.card.transaction-posted",
            "credit.statement.generated", "credit.payment.received", "credit.fee.charged",
            "credit.dispute.opened", "credit.dispute.resolved", "credit.loan.applied", "credit.loan.approved",
            "credit.loan.rejected", "credit.loan.disbursed", "credit.loan.emi-paid", "credit.loan.overdue",
            "wallet.created", "wallet.topped-up", "wallet.transfer.completed", "wallet.payment.captured",
            "wallet.refund.completed", "wallet.frozen", "wallet.unfrozen", "wallet.bank-load.completed",
            "wallet.bank-load.failed", "wallet.bank-unload.completed", "wallet.bank-unload.failed",
            "commerce.order.placed", "commerce.order.paid", "commerce.order.cancelled",
            "commerce.order.refunded", "commerce.return.approved",
            "chat.message.received", "stream.video.published"
    );

    private final TemplateRegistry registry = new TemplateRegistry();

    @Test
    void coversEveryCustomerFacingBlueprintEventType() {
        for (String eventType : CUSTOMER_FACING) {
            NotificationTemplate template = registry.find(eventType, 1).orElse(null);
            assertThat(template).as(eventType).isNotNull();
            assertThat(template.isInternal()).as(eventType).isFalse();
            assertThat(template.channels()).as(eventType).contains(NotificationChannel.IN_APP);
            assertThat(template.subjectTemplate()).as(eventType).isNotBlank();
            assertThat(template.bodyTemplate()).as(eventType).isNotBlank();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "banking.wallet-load.completed", "banking.wallet-load.failed",
            "banking.wallet-unload.completed", "banking.wallet-unload.failed",
            "banking.credit-disbursement.completed", "banking.credit-disbursement.failed",
            "banking.credit-debit.completed", "banking.credit-debit.failed"
    })
    void sagaRepliesAreKnownButInternal(String eventType) {
        assertThat(registry.find(eventType, 1)).hasValueSatisfying(t -> assertThat(t.isInternal()).isTrue());
    }

    @Test
    void unknownTypeAndUnsupportedVersionAreNotResolved() {
        assertThat(registry.find("banking.something.new", 1)).isEmpty();
        assertThat(registry.find("banking.transaction.posted", 2)).isEmpty();
        assertThat(registry.find(null, 1)).isEmpty();
    }

    @Test
    void securityEventsAreMandatoryCategory() {
        assertThat(registry.find("credit.card.blocked", 1).orElseThrow().category())
                .isEqualTo(NotificationCategory.SECURITY);
        assertThat(registry.find("banking.transaction.posted", 1).orElseThrow().category().isMandatory()).isTrue();
    }
}
