package com.finflow.commerce.order.dto;

/**
 * Optional body for starting fulfilment. Blank carrier and tracking number
 * are filled in by the order: FINFLOW and a generated tracking number.
 */
public record ShipmentRequest(
        String carrier,
        String trackingNumber
) {
}
