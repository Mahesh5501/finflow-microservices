package com.finflow.commerce.order.dto;

import com.finflow.commerce.order.domain.CommerceOrder;
import com.finflow.commerce.order.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Response DTO representing a complete commerce order.
 * A record is suitable because this DTO carries response data and does not need mutable fields.
 * Contains order information, pricing,  payment references, shipping address and all purchased order items.
 */
public record OrderResponse(
        Long orderId, // Database-generated order ID.
        String orderNumber, // Human-readable order reference.
        Long sellerId, // Seller that fulfilled this order (internal key; shown for support, not customer input).
        Long customerUserId, // Customer who placed the order.
        OrderStatus status, // Current order lifecycle status.
        BigDecimal totalAmount, // Final order amount.
        BigDecimal discountAmount, // Discount applied to the order.
        String couponCode, // Coupon code applied, if any.
        String currencyCode, // Currency used for this order, such as INR.
        ShippingAddressResponse shippingAddress, // Delivery address captured for the order. Converted into its response DTO.
        Long paymentWalletId, // Wallet used for payment, when available.
        Long paymentTransactionId, // Wallet transaction ID, when available.
        Instant createdAt, // Time at which the order was created.
        String carrier, // Carrier assigned when the order is shipped. Null until then.
        String trackingNumber, // Tracking number the customer uses after the merchant ships.
        Instant shippedAt, // When the tracking number was assigned.
        List<OrderItemResponse> items // All purchased items represented as response DTOs.
) {

    /**
     * Converts a CommerceOrder entity into an OrderResponse.
     * Keeping this mapping method here avoids repeating the same entity-to-response conversion in service methods.
     */
    public static OrderResponse from(CommerceOrder order) {
        return new OrderResponse(
                order.getOrderId(),
                order.getOrderNumber(),
                order.getOrganisationId(),
                order.getCustomerUserId(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getDiscountAmount(),
                order.getCouponCode(),
                order.getCurrencyCode(),
                ShippingAddressResponse.from(order.getShippingAddress()),
                order.getPaymentWalletId(),
                order.getPaymentTransactionId(),
                order.getCreatedAt(),
                order.getCarrier(),
                order.getTrackingNumber(),
                order.getShippedAt(),
                order.getItems().stream().map(OrderItemResponse::from).toList() // Convert every OrderItem entity into an OrderItemResponse. toList() creates the resulting list.
        );
    }
}
