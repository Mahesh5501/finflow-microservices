package com.finflow.commerce.order.application;

import com.finflow.commerce.cart.application.AbandonedCartCleanupService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * One tick, in this order: confirm known captures, release unpaid reservations, then drop old carts.
 * ShedLock keeps a second instance from releasing stock while the first is still reconciling.
 */
@Component
public class CommerceMaintenanceJob {

    private final PaymentRecoveryJob recovery;
    private final ReservationExpiryService reservations;
    private final AbandonedCartCleanupService carts;
    private final Duration reservationTtl;
    private final Duration cartTtl;

    public CommerceMaintenanceJob(
            PaymentRecoveryJob recovery,
            ReservationExpiryService reservations,
            AbandonedCartCleanupService carts,
            @Value("${commerce.maintenance.reservation-ttl-minutes:15}") long reservationTtlMinutes,
            @Value("${commerce.maintenance.cart-ttl-hours:72}") long cartTtlHours
    ) {
        this.recovery = recovery;
        this.reservations = reservations;
        this.carts = carts;
        this.reservationTtl = Duration.ofMinutes(Math.max(reservationTtlMinutes, 1));
        this.cartTtl = Duration.ofHours(Math.max(cartTtlHours, 1));
    }

    @Scheduled(fixedDelayString = "${commerce.maintenance.poll-ms:60000}")
    @SchedulerLock(name = "commerceMaintenance", lockAtMostFor = "PT5M", lockAtLeastFor = "PT10S")
    public void tick() {
        Instant now = Instant.now();
        recovery.recover();
        reservations.expireStaleReservations(now.minus(reservationTtl));
        carts.purgeAbandonedCarts(now.minus(cartTtl));
    }
}
