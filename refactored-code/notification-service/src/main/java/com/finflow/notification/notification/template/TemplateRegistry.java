package com.finflow.notification.notification.template;

import com.finflow.notification.notification.domain.NotificationCategory;
import com.finflow.notification.notification.domain.NotificationChannel;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.finflow.notification.notification.domain.NotificationCategory.ACCOUNT;
import static com.finflow.notification.notification.domain.NotificationCategory.CARD;
import static com.finflow.notification.notification.domain.NotificationCategory.LOAN;
import static com.finflow.notification.notification.domain.NotificationCategory.ORDER;
import static com.finflow.notification.notification.domain.NotificationCategory.SECURITY;
import static com.finflow.notification.notification.domain.NotificationCategory.TRANSACTION;
import static com.finflow.notification.notification.domain.NotificationCategory.WALLET;
import static com.finflow.notification.notification.domain.NotificationChannel.EMAIL;
import static com.finflow.notification.notification.domain.NotificationChannel.IN_APP;
import static com.finflow.notification.notification.domain.NotificationChannel.SMS;

/**
 * eventType -> template for every event type in blueprint section 5 (identity, banking, credit, wallet,
 * commerce). Placeholders: {@code {{payloadField}}} or {@code {{payloadField|default}}}.
 */
@Component
public class TemplateRegistry {

    private static final Set<NotificationChannel> ALL = EnumSet.of(EMAIL, SMS, IN_APP);
    private static final Set<NotificationChannel> EMAIL_IN_APP = EnumSet.of(EMAIL, IN_APP);

    private final Map<String, NotificationTemplate> templates = new LinkedHashMap<>();

    public TemplateRegistry() {
        registerIdentity();
        registerBanking();
        registerCredit();
        registerWallet();
        registerCommerce();
        registerChatAndVideo();
    }

    public Optional<NotificationTemplate> find(String eventType, int version) {
        if (eventType == null) {
            return Optional.empty();
        }
        NotificationTemplate template = templates.get(eventType);
        if (template == null || !template.supports(version)) {
            return Optional.empty();
        }
        return Optional.of(template);
    }

    public boolean isKnown(String eventType) {
        return eventType != null && templates.containsKey(eventType);
    }

    public Map<String, NotificationTemplate> all() {
        return Collections.unmodifiableMap(templates);
    }

    private void registerIdentity() {
        customer("identity.customer.registered", ACCOUNT, EMAIL_IN_APP,
                "Welcome to FinFlow, {{fullName|there}}",
                "Hi {{fullName|there}}, your FinFlow profile has been created. Complete your KYC to unlock "
                        + "accounts, cards, loans and wallet features.");
        customer("identity.kyc.submitted", ACCOUNT, EMAIL_IN_APP,
                "KYC documents received",
                "We have received your KYC submission and will review it shortly.");
        customer("identity.kyc.approved", ACCOUNT, ALL,
                "KYC approved",
                "Your KYC verification is approved. You can now open accounts and apply for cards and loans.");
        customer("identity.kyc.rejected", ACCOUNT, EMAIL_IN_APP,
                "KYC verification unsuccessful",
                "Your KYC submission could not be approved. Reason: {{reason|not specified}}. "
                        + "Please re-submit your documents in the app.");
        customer("identity.customer.status-changed", SECURITY, ALL,
                "Your FinFlow profile status changed",
                "Your customer status is now {{status}}. If you did not expect this change, contact support "
                        + "immediately.");
    }

    private void registerBanking() {
        customer("banking.account.opened", ACCOUNT, EMAIL_IN_APP,
                "Your {{type|bank}} account is open",
                "Your {{type|bank}} account {{accountNumberMasked}} ({{currency|INR}}) is now open and ready to use.");
        customer("banking.account.status-changed", SECURITY, ALL,
                "Bank account status changed",
                "Your account {{accountId}} is now {{status}}. Contact support if you did not request this change.");
        customer("banking.transaction.posted", TRANSACTION, ALL,
                "{{direction}} alert: {{currency|INR}} {{amount}}",
                "A {{type|transaction}} {{direction}} of {{currency|INR}} {{amount}} was posted to account "
                        + "{{accountId}}. Balance: {{currency|INR}} {{balanceAfter|-}}. Ref: {{reference|-}}.");
        customer("banking.transaction.reversed", TRANSACTION, ALL,
                "Transaction reversed",
                "Transaction {{originalTransactionId}} for {{amount}} was reversed (reversal ref "
                        + "{{transactionId}}).");
        customer("banking.low-balance", ACCOUNT, ALL,
                "Low balance alert",
                "The available balance {{availableBalance}} on account {{accountId}} is below the minimum "
                        + "balance of {{minimumBalance}}.");
        // Saga replies: customers are notified via wallet.bank-load.*, wallet.bank-unload.*,
        // credit.loan.disbursed and credit.payment.received / credit.loan.emi-paid instead.
        internal("banking.wallet-load.completed");
        internal("banking.wallet-load.failed");
        internal("banking.wallet-unload.completed");
        internal("banking.wallet-unload.failed");
        internal("banking.credit-disbursement.completed");
        internal("banking.credit-disbursement.failed");
        internal("banking.credit-debit.completed");
        internal("banking.credit-debit.failed");
    }

    private void registerCredit() {
        customer("credit.card.application-submitted", CARD, EMAIL_IN_APP,
                "Credit card application received",
                "We received your credit card application {{applicationId|}}. We will notify you once it is "
                        + "reviewed.");
        customer("credit.card.application-approved", CARD, ALL,
                "Credit card application approved",
                "Congratulations! Your credit card application is approved with a credit limit of INR "
                        + "{{creditLimit|-}}.");
        customer("credit.card.application-rejected", CARD, EMAIL_IN_APP,
                "Credit card application update",
                "We are unable to approve your credit card application at this time. Reason: "
                        + "{{reason|not specified}}.");
        customer("credit.card.issued", CARD, EMAIL_IN_APP,
                "Your credit card has been issued",
                "Your credit card ending {{cardLast4}} has been issued. Activate it in the app to start using it.");
        customer("credit.card.activated", SECURITY, ALL,
                "Credit card activated",
                "Your credit card ending {{cardLast4}} is now active. If this was not you, block the card "
                        + "immediately.");
        customer("credit.card.blocked", SECURITY, ALL,
                "Credit card blocked",
                "Your credit card ending {{cardLast4}} has been blocked. Reason: {{reason|not specified}}.");
        customer("credit.card.pin-changed", SECURITY, ALL,
                "Card PIN changed",
                "The PIN for your credit card ending {{cardLast4}} was changed. If this was not you, contact "
                        + "support immediately.");
        customer("credit.card.transaction-posted", TRANSACTION, ALL,
                "Card spend: {{currency|INR}} {{amount}}",
                "Your credit card ending {{cardLast4}} was used for {{currency|INR}} {{amount}} at "
                        + "{{merchant|a merchant}}. Available credit: {{currency|INR}} {{availableCredit|-}}.");
        customer("credit.statement.generated", CARD, EMAIL_IN_APP,
                "Your card statement is ready",
                "Statement for card ending {{cardLast4}}: total due INR {{totalDue}}, minimum due INR "
                        + "{{minimumDue}}, payable by {{dueDate}}.");
        customer("credit.payment.received", TRANSACTION, ALL,
                "Card payment received",
                "We received your payment of INR {{amount}} for card ending {{cardLast4}}. Thank you.");
        customer("credit.fee.charged", TRANSACTION, ALL,
                "Fee charged on your card",
                "A {{feeType|fee}} of INR {{amount}} was charged to your card ending {{cardLast4}}.");
        customer("credit.dispute.opened", CARD, EMAIL_IN_APP,
                "Dispute opened",
                "Your dispute {{disputeId|}} for INR {{amount|-}} on card ending {{cardLast4}} has been opened. "
                        + "We will update you on the outcome.");
        customer("credit.dispute.resolved", CARD, EMAIL_IN_APP,
                "Dispute resolved",
                "Your dispute {{disputeId|}} on card ending {{cardLast4}} has been resolved: "
                        + "{{resolution|see the app for details}}.");
        customer("credit.loan.applied", LOAN, EMAIL_IN_APP,
                "Loan application received",
                "We received your loan application {{loanId|}} for INR {{amount|-}}.");
        customer("credit.loan.approved", LOAN, ALL,
                "Loan approved",
                "Your loan {{loanId}} for INR {{amount|-}} is approved. EMI: INR {{emiAmount|-}} for "
                        + "{{tenureMonths|-}} months.");
        customer("credit.loan.rejected", LOAN, EMAIL_IN_APP,
                "Loan application update",
                "We are unable to approve loan application {{loanId|}}. Reason: {{reason|not specified}}.");
        customer("credit.loan.disbursed", TRANSACTION, ALL,
                "Loan disbursed",
                "INR {{amount}} for loan {{loanId}} has been credited to your linked account.");
        customer("credit.loan.emi-paid", TRANSACTION, ALL,
                "EMI payment received",
                "We received an EMI payment of INR {{amount}} for loan {{loanId}}. Outstanding principal: INR "
                        + "{{outstandingPrincipal|-}}.");
        customer("credit.loan.overdue", LOAN, ALL,
                "Loan EMI overdue",
                "Your EMI of INR {{amount|-}} for loan {{loanId}} is overdue since {{dueDate|-}}. Please pay to "
                        + "avoid penalties.");
    }

    private void registerWallet() {
        customer("wallet.created", WALLET, EMAIL_IN_APP,
                "Your FinFlow wallet is ready",
                "Your wallet {{walletId}} ({{currency|INR}}) has been created.");
        customer("wallet.topped-up", TRANSACTION, ALL,
                "Wallet topped up",
                "{{currency|INR}} {{amount}} was added to your wallet. Balance: {{currency|INR}} {{balanceAfter|-}}.");
        customer("wallet.transfer.completed", TRANSACTION, ALL,
                "Wallet transfer completed",
                "Your wallet transfer of {{currency|INR}} {{amount}} is complete. Ref: {{transferId|-}}.");
        customer("wallet.payment.captured", TRANSACTION, ALL,
                "Wallet payment successful",
                "{{currency|INR}} {{amount}} was paid from your wallet. Ref: {{reference|-}}.");
        customer("wallet.refund.completed", TRANSACTION, ALL,
                "Wallet refund received",
                "{{currency|INR}} {{amount}} was refunded to your wallet. Ref: {{reference|-}}.");
        customer("wallet.frozen", SECURITY, ALL,
                "Wallet frozen",
                "Your wallet {{walletId}} has been frozen. Reason: {{reason|not specified}}. Contact support for "
                        + "help.");
        customer("wallet.unfrozen", SECURITY, ALL,
                "Wallet unfrozen",
                "Your wallet {{walletId}} is active again.");
        customer("wallet.bank-load.completed", TRANSACTION, ALL,
                "Money added from your bank account",
                "{{currency|INR}} {{amount}} from your bank account was added to your wallet.");
        customer("wallet.bank-load.failed", TRANSACTION, ALL,
                "Bank to wallet transfer failed",
                "We could not add {{currency|INR}} {{amount}} from your bank account to your wallet. Reason: "
                        + "{{reason|not specified}}.");
        customer("wallet.bank-unload.completed", TRANSACTION, ALL,
                "Wallet to bank transfer completed",
                "{{currency|INR}} {{amount}} was sent from your wallet to your bank account.");
        customer("wallet.bank-unload.failed", TRANSACTION, ALL,
                "Wallet to bank transfer failed",
                "We could not send {{currency|INR}} {{amount}} to your bank account; the amount was returned to "
                        + "your wallet. Reason: {{reason|not specified}}.");
    }

    private void registerCommerce() {
        customer("commerce.order.placed", ORDER, EMAIL_IN_APP,
                "Order placed: {{orderNumber|your order}}",
                "Your order {{orderNumber|}} for {{currency|INR}} {{totalAmount|-}} has been placed.");
        customer("commerce.order.paid", ORDER, EMAIL_IN_APP,
                "Payment received for order {{orderNumber|}}",
                "We received payment of {{currency|INR}} {{totalAmount|-}} for order {{orderNumber|}}.");
        customer("commerce.order.cancelled", ORDER, EMAIL_IN_APP,
                "Order cancelled: {{orderNumber|your order}}",
                "Your order {{orderNumber|}} was cancelled. Any payment taken will be refunded to your wallet.");
        customer("commerce.order.refunded", TRANSACTION, EMAIL_IN_APP,
                "Refund issued for order {{orderNumber|}}",
                "A refund of {{currency|INR}} {{refundAmount|-}} for order {{orderNumber|}} was issued to your "
                        + "wallet.");
        customer("commerce.return.approved", ORDER, EMAIL_IN_APP,
                "Return approved for order {{orderNumber|}}",
                "Your return request {{returnId|}} for order {{orderNumber|}} has been approved.");
    }

    private void registerChatAndVideo() {
        customer("chat.message.received", ACCOUNT, Set.of(IN_APP),
                "New message",
                "{{body}}");
        customer("stream.video.published", ACCOUNT, Set.of(IN_APP),
                "Your video is live",
                "\"{{title}}\" is now in the catalogue.");
    }

    private void customer(
            String eventType,
            NotificationCategory category,
            Set<NotificationChannel> channels,
            String subject,
            String body
    ) {
        templates.put(eventType, new NotificationTemplate(eventType, 1, category, channels, subject, body));
    }

    private void internal(String eventType) {
        templates.put(eventType, new NotificationTemplate(eventType, 1, null, Set.of(), "", ""));
    }
}
