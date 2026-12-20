package com.finflow.commerce.order.application;

import com.finflow.commerce.audit.AuditService;
import com.finflow.commerce.order.domain.CommerceOrder;
import com.finflow.commerce.order.domain.OrderItem;
import com.finflow.commerce.order.domain.OrderStatus;
import com.finflow.commerce.order.domain.PaymentOutbox;
import com.finflow.commerce.catalogue.domain.Product;
import com.finflow.commerce.integration.event.CommerceEventPublisher;
import com.finflow.commerce.integration.event.CommerceEventType;
import com.finflow.commerce.order.application.CommerceEvents;
import com.finflow.commerce.exception.ApiException;
import com.finflow.commerce.payment.PaymentChargeRequest;
import com.finflow.commerce.payment.PaymentOutcome;
import com.finflow.commerce.payment.PaymentGateway;
import com.finflow.commerce.payment.PaymentRefundRequest;
import com.finflow.commerce.payment.PaymentResult;
import com.finflow.commerce.order.persistence.CommerceOrderRepository;
import com.finflow.commerce.order.persistence.PaymentOutboxRepository;
import com.finflow.commerce.catalogue.persistence.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Handles communication with the payment provider and applies its result
 * to the Commerce Service database.
 *
 * External payment calls happen outside the database transaction.
 * Order and outbox updates happen in a short follow-up transaction.
 *
 * Order application coordinator called by CommerceService and reused by
 * ReturnService for refunds. It depends on PaymentGateway, never wallet persistence.
 * Order/outbox/product repositories apply local state; TransactionTemplate defines
 * short REQUIRED transactions; CommerceEventPublisher emits the resulting paid event.
 * Constructor injection expresses dependency inversion: swapping the provider leaves
 * the order workflow unchanged. @Service is needed for injection; an explicit @Bean
 * is the alternative. Avoid a class-wide @Transactional annotation around HTTP.
 *
 * Charge flow: read detached order/work -> HTTP with stable commerce-pay-{orderId}
 * key -> transaction reloads and applies result -> publish ORDER_PAID after callback.
 * APPROVED confirms; DECLINED releases stock; UNCERTAIN retains stock and payment work.
 * TransactionTemplate avoids self-invocation problems with a private result method.
 * It joins an ambient transaction, so callers must keep the documented no-outer-TX
 * contract. Removing the template loses atomic order/outbox/stock settlement.
 *
 * Refund uses commerce-refund-{orderId} against the order capture and is capped at that amount.
 * PaymentRecoveryJob confirms ACTION_REQUIRED when the wallet already captured, and refunds a
 * capture that arrives after reservation expiry. Customer cancel and merchant return still
 * require an APPROVED refund before local stock moves.
 */
@Service
public class PaymentSettlementService {

    // Loads and updates commerce orders.
    private final CommerceOrderRepository orderRepository;

    // Tracks the payment operation associated with an order.
    private final PaymentOutboxRepository outboxRepository;

    // Used to release reserved stock when payment is declined.
    private final ProductRepository productRepository;

    // Abstraction for the payment provider.
    // The actual implementation may use a wallet service or simulator.
    private final PaymentGateway paymentPort;

    // Allows us to explicitly define short database transaction boundaries.
    private final TransactionTemplate transactionTemplate;

    // Publishes the ORDER_PAID event after successful settlement.
    private final CommerceEventPublisher eventPublisher;

    // Records every payment outcome and refund attempt.
    private final AuditService auditService;

    // Constructor injection makes all dependencies explicit.
    public PaymentSettlementService(
            CommerceOrderRepository orderRepository,
            PaymentOutboxRepository outboxRepository,
            ProductRepository productRepository,
            PaymentGateway paymentPort,
            TransactionTemplate transactionTemplate,
            CommerceEventPublisher eventPublisher,
            AuditService auditService
    ) {
        this.orderRepository = orderRepository;
        this.outboxRepository = outboxRepository;
        this.productRepository = productRepository;
        this.paymentPort = paymentPort;
        this.transactionTemplate = transactionTemplate;
        this.eventPublisher = eventPublisher;
        this.auditService = auditService;
    }

    /**
     * Attempts to charge the customer for an order.
     */
    public CommerceOrder settleCharge(Long orderId, String accessToken) {

        // Read the order before calling the external payment service.
        // This is a detached/read snapshot, not a long-running DB transaction.
        CommerceOrder snapshot = orderRepository.findById(orderId)
                .orElseThrow(() -> ApiException.notFound(
                        "ORDER_NOT_FOUND",
                        "Order not found: " + orderId
                ));

        // Only unpaid orders that are awaiting payment or require action
        // should proceed to the payment provider.
        if (snapshot.getStatus() != OrderStatus.PENDING_PAYMENT
                && snapshot.getStatus() != OrderStatus.ACTION_REQUIRED) {

            // The order is already in another state.
            // Return the latest database representation instead of charging.
            return transactionTemplate.execute(status -> {
                CommerceOrder managed = orderRepository.findById(orderId)
                        .orElseThrow();

                // Initialize lazy-loaded items while the transaction is active.
                // Response mapping may access these after this method returns.
                managed.getItems().size();

                return managed;
            });
        }

        // The payment outbox stores information associated with the
        // payment attempt, including the simulator hint.
        PaymentOutbox outbox = outboxRepository.findByOrderId(orderId)
                .orElseThrow(() -> ApiException.conflict(
                        "OUTBOX_MISSING",
                        "Payment outbox missing for order " + orderId
                ));

        // IMPORTANT:
        // This is an external service call.
        // It is intentionally outside the database transaction.
        //
        // The idempotency key is stable for this order so retries can be
        // recognized by the payment provider.
        PaymentResult payment = paymentPort.charge(
                new PaymentChargeRequest(
                        snapshot.getCustomerUserId(),
                        snapshot.getTotalAmount(),
                        snapshot.getCurrencyCode(),
                        chargeIdempotencyKey(snapshot.getOrderId()),
                        accessToken,
                        snapshot.getOrderId(),
                        snapshot.getOrganisationId(),
                        parseHint(outbox.getSandboxHint())
                )
        );

        // Apply the provider's result in a short database transaction.
        // ORDER_PAID is written to the domain-event outbox inside that TX
        // so commit + event intent are atomic; the relay publishes after commit.
        return transactionTemplate.execute(
                status -> applyChargeResult(orderId, payment)
        );
    }

    /**
     * Refunds the customer for the supplied order.
     *
     * The refund is an external operation and is not part of a local
     * database transaction.
     */
    public void settleRefund(CommerceOrder order, String accessToken) {

        PaymentResult refund = paymentPort.refund(
                new PaymentRefundRequest(
                        order.getCustomerUserId(),
                        order.getPaymentWalletId(),
                        order.getTotalAmount(),
                        refundIdempotencyKey(order.getOrderId()),
                        accessToken,
                        order.getOrderId()
                )
        );

        // A refund is considered successful only when the provider
        // explicitly reports APPROVED.
        if (refund.outcome() != PaymentOutcome.APPROVED) {
            auditService.recordFailure("ORDER_REFUND", AuditService.ORDER, order.getOrderId(),
                    "outcome=" + refund.outcome() + " code=" + refund.failureCode());
            throw ApiException.conflict(
                    "REFUND_FAILED",
                    "Wallet refund failed: "
                            + (refund.failureCode() == null
                            ? refund.outcome()
                            : refund.failureCode())
            );
        }
        auditService.record("ORDER_REFUND", AuditService.ORDER, order.getOrderId(),
                "amount=" + order.getTotalAmount() + " walletTx=" + refund.walletTransactionId());
    }

    /**
     * Applies a capture the wallet already committed while commerce was ACTION_REQUIRED.
     * Does not call the wallet again.
     */
    public boolean confirmCaptured(Long orderId, Long walletId, Long journalId) {
        CommerceOrder current = orderRepository.findById(orderId).orElse(null);
        if (current == null || current.getStatus() != OrderStatus.ACTION_REQUIRED) {
            return false;
        }
        transactionTemplate.execute(status -> applyChargeResult(orderId, PaymentResult.approved(walletId, journalId)));
        return true;
    }

    /** Records that an expired order's leftover capture was refunded. The order stays EXPIRED. */
    public void noteCompensatingRefund(Long orderId) {
        transactionTemplate.executeWithoutResult(status -> outboxRepository.findByOrderId(orderId).ifPresent(outbox -> {
            if (outbox.getStatus() != com.finflow.commerce.order.domain.OutboxStatus.DONE) {
                outbox.markFailed("CAPTURE_REFUNDED_AFTER_EXPIRY");
                outboxRepository.save(outbox);
            }
            auditService.record("ORDER_EXPIRY_REFUND", AuditService.ORDER, orderId, "compensating refund");
        }));
    }

    /** Stable per order so wallet-service dedupes retried debits; at most one charge per order. */
    public static String chargeIdempotencyKey(Long orderId) {
        return "commerce-pay-" + orderId;
    }

    /** Stable per order: cancel-refund and return-refund share it, so an order is refunded at most once. */
    public static String refundIdempotencyKey(Long orderId) {
        return "commerce-refund-" + orderId;
    }

    /**
     * Applies the external payment result to the order and payment outbox.
     *
     * This method is called inside TransactionTemplate's transaction.
     */
    private CommerceOrder applyChargeResult(
            Long orderId,
            PaymentResult payment
    ) {

        // Reload the order inside the transaction.
        CommerceOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> ApiException.notFound(
                        "ORDER_NOT_FOUND",
                        "Order not found: " + orderId
                ));

        // Load the corresponding payment outbox record.
        PaymentOutbox outbox = outboxRepository.findByOrderId(orderId)
                .orElseThrow(() -> ApiException.conflict(
                        "OUTBOX_MISSING",
                        "Payment outbox missing for order " + orderId
                ));

        // Avoid applying another result if the order has already reached
        // one of these final payment states.
        if (order.getStatus() == OrderStatus.CONFIRMED
                || order.getStatus() == OrderStatus.PAYMENT_FAILED) {
            return order;
        }

        // Mark the payment operation as being processed.
        outbox.markProcessing();

        // Different provider outcomes require different business actions.
        switch (payment.outcome()) {

            case APPROVED -> {
                // Save the wallet and transaction references returned
                // by the payment provider.
                // Simulated approval moves no wallet money and has no references.
                // The explicit provider marker avoids inventing ledger IDs or
                // relaxing recordPayment's validation for a real wallet result.
                if (!payment.simulated()) {
                    order.recordPayment(payment.walletId(), payment.walletTransactionId());
                }

                // Payment succeeded: confirm the order.
                order.transitionTo(OrderStatus.CONFIRMED);

                // Mark the payment outbox operation as complete.
                outbox.markDone();

                // Durable domain-event outbox row (same TX as confirmation).
                eventPublisher.publish(
                        CommerceEvents.of(order, CommerceEventType.ORDER_PAID)
                );
                auditService.record("ORDER_PAID", AuditService.ORDER, orderId,
                        "status=CONFIRMED walletTx=" + payment.walletTransactionId());
            }

            case DECLINED -> {
                // Payment failed: release the stock reserved during checkout.
                releaseStock(order);

                // Mark the order as payment failed.
                order.transitionTo(OrderStatus.PAYMENT_FAILED);

                // Record why the payment operation failed.
                outbox.markFailed(
                        payment.failureCode() == null
                                ? "DECLINED"
                                : payment.failureCode()
                );
                auditService.record("ORDER_PAYMENT_DECLINED", AuditService.ORDER, orderId,
                        "status=PAYMENT_FAILED code=" + payment.failureCode());
            }

            case UNCERTAIN -> {
                // We do not know whether the provider processed the payment.
                // Do not release stock or assume that payment failed.
                // A replay or /pay retry can be uncertain again. The domain state
                // machine rejects ACTION_REQUIRED -> ACTION_REQUIRED, so retain the
                // existing state while recording the latest pending work result.
                if (order.getStatus() != OrderStatus.ACTION_REQUIRED) {
                    order.transitionTo(OrderStatus.ACTION_REQUIRED);
                }

                // Keep the operation pending for further investigation/retry.
                outbox.markPending(
                        payment.failureCode() == null
                                ? "UNCERTAIN"
                                : payment.failureCode()
                );
                auditService.record("ORDER_PAYMENT_UNCERTAIN", AuditService.ORDER, orderId,
                        "status=ACTION_REQUIRED code=" + payment.failureCode());
            }
        }

        // Persist the order changes.
        // The outbox is also a managed entity and its changes are persisted
        // through JPA dirty checking within this transaction.
        CommerceOrder saved = orderRepository.save(order);

        // Initialize lazy-loaded items before the transaction ends.
        saved.getItems().size();

        return saved;
    }

    /**
     * Restores the stock reserved for every item in the order.
     */
    private void releaseStock(CommerceOrder order) {

        for (OrderItem item : order.getItems()) {

            // Load the product associated with the order item.
            Product product = productRepository.findById(item.getProductId())
                    .orElseThrow(() -> ApiException.notFound(
                            "PRODUCT_NOT_FOUND",
                            "Product missing during stock release"
                    ));

            // Restore the reserved quantity.
            product.releaseStock(item.getQuantity());
        }
    }

    /**
     * Converts a stored simulator hint into a PaymentOutcome.
     *
     * Invalid or missing hints are treated as null.
     */
    private static PaymentOutcome parseHint(String raw) {

        if (raw == null || raw.isBlank()) {
            return null;
        }

        try {
            return PaymentOutcome.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            // An invalid hint should not crash payment settlement.
            return null;
        }
    }
}
