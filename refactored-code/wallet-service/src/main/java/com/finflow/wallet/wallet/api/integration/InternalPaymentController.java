package com.finflow.wallet.wallet.api.integration;

import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.merchant.MerchantPaymentService;
import com.finflow.wallet.merchant.dto.PaymentResponse;
import com.finflow.wallet.merchant.dto.RefundResponse;
import com.finflow.wallet.security.InternalTokenFilter;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service payment lookup and compensating refund. Not exposed by the gateway.
 * Commerce uses this to finish ACTION_REQUIRED orders and to refund a capture that landed after reservation expiry.
 */
@RestController
@RequestMapping("/internal/v1/payments/orders")
@Validated
public class InternalPaymentController {

    private final MerchantPaymentService payments;

    public InternalPaymentController(MerchantPaymentService payments) {
        this.payments = payments;
    }

    @GetMapping("/{orderId}")
    @PreAuthorize("hasAuthority('" + InternalTokenFilter.AUTHORITY + "')")
    public PaymentResponse get(@PathVariable @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._:-]+") String orderId) {
        return payments.findCaptured(orderId)
                .orElseThrow(() -> ApiException.notFound("PAYMENT_NOT_FOUND", "No payment for order " + orderId));
    }

    @PostMapping("/{orderId}/refunds")
    @PreAuthorize("hasAuthority('" + InternalTokenFilter.AUTHORITY + "')")
    public RefundResponse refund(
            @PathVariable @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._:-]+") String orderId,
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        RefundResponse response = payments.refundAsPlatform(orderId, idempotencyKey);
        if (response == null) {
            throw ApiException.conflict("REFUND_FAILED", "Refund did not complete");
        }
        return response;
    }
}
