package com.finflow.commerce.order.domain;

import com.finflow.commerce.exception.ApiException;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommerceOrderShipmentTest {

    @Test
    void blankShipmentUsesFinflowAndTheOrderId() throws Exception {
        CommerceOrder order = new CommerceOrder(1L, 2L, "INR");
        Field id = CommerceOrder.class.getDeclaredField("orderId");
        id.setAccessible(true);
        id.set(order, 42L);

        order.recordShipment("  ", null, Instant.parse("2026-12-20T12:00:00.123456Z"));

        assertThat(order.getCarrier()).isEqualTo("FINFLOW");
        assertThat(order.getTrackingNumber()).isEqualTo("FF0000000042");
        assertThat(order.getShippedAt()).isEqualTo(Instant.parse("2026-12-20T12:00:00.123Z"));
    }

    @Test
    void suppliedTrackingIsStoredOnce() {
        CommerceOrder order = new CommerceOrder(1L, 2L, "INR");
        order.recordShipment("blue dart", "awb-1001", Instant.parse("2026-12-20T12:00:00Z"));

        assertThat(order.getCarrier()).isEqualTo("BLUE DART");
        assertThat(order.getTrackingNumber()).isEqualTo("AWB-1001");
        assertThatThrownBy(() -> order.recordShipment("FINFLOW", "AWB-1002", Instant.parse("2026-12-20T13:00:00Z")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("already has a tracking number");
    }

    @Test
    void shortTrackingNumberIsRejected() {
        CommerceOrder order = new CommerceOrder(1L, 2L, "INR");
        assertThatThrownBy(() -> order.recordShipment("FINFLOW", "AB12", Instant.parse("2026-12-20T12:00:00Z")))
                .isInstanceOf(ApiException.class);
    }
}
