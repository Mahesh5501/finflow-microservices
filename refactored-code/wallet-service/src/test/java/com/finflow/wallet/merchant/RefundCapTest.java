package com.finflow.wallet.merchant;

import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.merchant.dto.CaptureRequest;
import com.finflow.wallet.merchant.dto.PaymentResponse;
import com.finflow.wallet.merchant.dto.RefundRequest;
import com.finflow.wallet.merchant.dto.RefundResponse;
import com.finflow.wallet.payment.TopUpPaymentMethod;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.support.TestUsers;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.dto.TopUpRequest;
import com.finflow.wallet.wallet.dto.WalletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class RefundCapTest {

    @Autowired
    private WalletService walletService;
    @Autowired
    private MerchantPaymentService paymentService;

    private AuthenticatedUser customer;
    private WalletResponse wallet;

    @BeforeEach
    void setUp() {
        customer = TestUsers.customer(92001L);
        wallet = walletService.createWallet(customer, "INR");
        walletService.topUp(wallet.walletId(), customer, new TopUpRequest(new BigDecimal("1000.00"), TopUpPaymentMethod.CARD, "pg-r"));
    }

    @Test
    void partialRefundsUpToCapturedAmount() {
        paymentService.capture(wallet.walletId(), customer, new CaptureRequest("ORD-R1", new BigDecimal("300.00"), 5L, null));

        RefundResponse first = paymentService.refund("ORD-R1", customer, new RefundRequest(new BigDecimal("100.00"), "a", null), "k1");
        assertEquals(PaymentStatus.PARTIALLY_REFUNDED, first.paymentStatus());

        RefundResponse second = paymentService.refund("ORD-R1", customer, new RefundRequest(new BigDecimal("200.00"), "b", null), "k2");
        assertEquals(PaymentStatus.REFUNDED, second.paymentStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(second.refundableAmount()));

        ApiException ex = assertThrows(ApiException.class,
                () -> paymentService.refund("ORD-R1", customer, new RefundRequest(new BigDecimal("0.01"), "c", null), "k3"));
        assertEquals("REFUND_EXCEEDS_CAPTURED", ex.getCode());
        assertEquals(0, new BigDecimal("1000.00").compareTo(walletService.getWallet(wallet.walletId(), customer).balance()));
    }

    @Test
    void refundLargerThanCaptureIsRejected() {
        paymentService.capture(wallet.walletId(), customer, new CaptureRequest("ORD-R2", new BigDecimal("50.00"), 5L, null));
        ApiException ex = assertThrows(ApiException.class,
                () -> paymentService.refund("ORD-R2", customer, new RefundRequest(new BigDecimal("50.01"), null, null), "k"));
        assertEquals("REFUND_EXCEEDS_CAPTURED", ex.getCode());
    }

    @Test
    void omittedAmountRefundsRemainder() {
        paymentService.capture(wallet.walletId(), customer, new CaptureRequest("ORD-R3", new BigDecimal("80.00"), 5L, null));
        paymentService.refund("ORD-R3", customer, new RefundRequest(new BigDecimal("30.00"), null, null), "k1");
        RefundResponse rest = paymentService.refund("ORD-R3", customer, new RefundRequest(null, "full", null), "k2");
        assertEquals(0, new BigDecimal("50.00").compareTo(rest.amount()));
        assertEquals(PaymentStatus.REFUNDED, rest.paymentStatus());
    }

    @Test
    void sameRefundReferenceIsReplayedNotDoubled() {
        paymentService.capture(wallet.walletId(), customer, new CaptureRequest("ORD-R4", new BigDecimal("80.00"), 5L, null));
        RefundResponse a = paymentService.refund("ORD-R4", customer, new RefundRequest(new BigDecimal("10.00"), null, "ret-1"), "k1");
        RefundResponse b = paymentService.refund("ORD-R4", customer, new RefundRequest(new BigDecimal("10.00"), null, "ret-1"), "k2");
        assertFalse(a.replayed());
        assertTrue(b.replayed());
        assertEquals(a.refundId(), b.refundId());
        assertEquals(0, new BigDecimal("10.00").compareTo(b.refundedTotal()));
    }

    @Test
    void captureIsIdempotentOnOrderId() {
        PaymentResponse first = paymentService.capture(wallet.walletId(), customer,
                new CaptureRequest("ORD-R5", new BigDecimal("25.00"), 5L, null));
        PaymentResponse again = paymentService.capture(wallet.walletId(), customer,
                new CaptureRequest("ORD-R5", new BigDecimal("25.00"), 5L, null));
        assertTrue(again.replayed());
        assertEquals(first.paymentId(), again.paymentId());
        assertEquals(0, new BigDecimal("975.00").compareTo(walletService.getWallet(wallet.walletId(), customer).balance()));

        ApiException ex = assertThrows(ApiException.class, () -> paymentService.capture(wallet.walletId(), customer,
                new CaptureRequest("ORD-R5", new BigDecimal("26.00"), 5L, null)));
        assertEquals("ORDER_ALREADY_CAPTURED", ex.getCode());
    }

    @Test
    void merchantOfTheOrderMayRefundButOtherMerchantsMayNot() {
        paymentService.capture(wallet.walletId(), customer, new CaptureRequest("ORD-R6", new BigDecimal("40.00"), 77L, null));
        RefundResponse ok = paymentService.refund("ORD-R6", TestUsers.merchant(5001L, 77L),
                new RefundRequest(new BigDecimal("40.00"), null, null), "m1");
        assertEquals(PaymentStatus.REFUNDED, ok.paymentStatus());

        paymentService.capture(wallet.walletId(), customer, new CaptureRequest("ORD-R7", new BigDecimal("40.00"), 77L, null));
        ApiException ex = assertThrows(ApiException.class, () -> paymentService.refund("ORD-R7",
                TestUsers.merchant(5002L, 78L), new RefundRequest(new BigDecimal("1.00"), null, null), "m2"));
        assertEquals("FORBIDDEN", ex.getCode());
    }
}
