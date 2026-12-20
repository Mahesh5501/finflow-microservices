package com.finflow.commerce.order.application;

import com.finflow.commerce.order.domain.CommerceOrder;
import com.finflow.commerce.order.domain.OrderStatus;
import com.finflow.commerce.order.persistence.CommerceOrderRepository;
import com.finflow.commerce.payment.WalletCaptureProbe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Closes the gap between an uncertain wallet call and a later confirmed capture.
 * Runs outside the customer request. Does not charge again: it only reads the wallet and applies the known result.
 */
@Service
public class PaymentRecoveryJob {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryJob.class);

    private final CommerceOrderRepository orders;
    private final PaymentSettlementService settlement;
    private final WalletCaptureProbe probe;

    public PaymentRecoveryJob(
            CommerceOrderRepository orders,
            PaymentSettlementService settlement,
            ObjectProvider<WalletCaptureProbe> probes
    ) {
        this.orders = orders;
        this.settlement = settlement;
        this.probe = probes.getIfAvailable(WalletCaptureProbe.Unavailable::new);
    }

    public int recover() {
        int confirmed = confirmActionRequired();
        int compensated = compensateExpiredCaptures();
        if (confirmed + compensated > 0) {
            log.info("Payment recovery confirmed={} compensated={}", confirmed, compensated);
        }
        return confirmed + compensated;
    }

    private int confirmActionRequired() {
        List<CommerceOrder> stuck = orders.findTop50ByStatusOrderByCreatedAtAsc(OrderStatus.ACTION_REQUIRED);
        int count = 0;
        for (CommerceOrder order : stuck) {
            var captured = probe.find(order.getOrderId());
            if (captured.isEmpty()) {
                continue;
            }
            if ("REFUNDED".equals(captured.get().status())) {
                continue;
            }
            if (settlement.confirmCaptured(order.getOrderId(), captured.get().walletId(), captured.get().journalId())) {
                count++;
            }
        }
        return count;
    }

    /**
     * A capture that lands after the reservation TTL must not keep the customer's money
     * while the order is already EXPIRED. Refund the remainder and leave the order expired.
     */
    private int compensateExpiredCaptures() {
        List<CommerceOrder> expired = orders.findTop50ByStatusOrderByCreatedAtAsc(OrderStatus.EXPIRED);
        int count = 0;
        for (CommerceOrder order : expired) {
            var captured = probe.find(order.getOrderId());
            if (captured.isEmpty() || "REFUNDED".equals(captured.get().status())) {
                continue;
            }
            String key = PaymentSettlementService.refundIdempotencyKey(order.getOrderId()) + "-expiry";
            if (probe.refundRemaining(order.getOrderId(), key)) {
                settlement.noteCompensatingRefund(order.getOrderId());
                count++;
            }
        }
        return count;
    }
}
