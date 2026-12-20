package com.finflow.wallet.merchant;

import com.finflow.wallet.audit.AuditService;
import com.finflow.wallet.common.Money;
import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.ledger.JournalDraft;
import com.finflow.wallet.ledger.JournalType;
import com.finflow.wallet.ledger.LedgerService;
import com.finflow.wallet.ledger.PostedJournal;
import com.finflow.wallet.limits.LimitPolicy;
import com.finflow.wallet.merchant.dto.CaptureRequest;
import com.finflow.wallet.merchant.dto.PaymentResponse;
import com.finflow.wallet.merchant.dto.RefundRequest;
import com.finflow.wallet.merchant.dto.RefundResponse;
import com.finflow.wallet.outbox.EventTypes;
import com.finflow.wallet.outbox.OutboxWriter;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.security.WalletProperties;
import com.finflow.wallet.wallet.application.WalletAccess;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.domain.SystemAccount;
import com.finflow.wallet.wallet.domain.Wallet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Commerce payment capture (DR wallet / CR MERCHANT_SETTLEMENT) and refunds (DR MERCHANT_SETTLEMENT / CR wallet).
 * Capture is idempotent on {@code orderId}; refunds are capped at the captured amount under a row lock on the payment.
 */
@Service
public class MerchantPaymentService {

    private final WalletPaymentRepository paymentRepository;
    private final WalletRefundRepository refundRepository;
    private final LedgerService ledger;
    private final LimitPolicy limitPolicy;
    private final WalletAccess access;
    private final OutboxWriter outbox;
    private final AuditService audit;
    private final String merchantPermission;
    private final String managePermission;

    public MerchantPaymentService(
            WalletPaymentRepository paymentRepository,
            WalletRefundRepository refundRepository,
            LedgerService ledger,
            LimitPolicy limitPolicy,
            WalletAccess access,
            OutboxWriter outbox,
            AuditService audit,
            WalletProperties properties
    ) {
        this.paymentRepository = paymentRepository;
        this.refundRepository = refundRepository;
        this.ledger = ledger;
        this.limitPolicy = limitPolicy;
        this.access = access;
        this.outbox = outbox;
        this.audit = audit;
        this.merchantPermission = properties.getSecurity().getMerchantPermission();
        this.managePermission = properties.getSecurity().getManagePermission();
    }

    @Transactional
    public PaymentResponse capture(Long walletId, AuthenticatedUser caller, CaptureRequest request) {
        var existing = paymentRepository.findByOrderId(request.orderId());
        if (existing.isPresent()) {
            return replayCapture(existing.get(), walletId, caller, request);
        }

        Wallet wallet = ledger.lock(walletId);
        access.requireOwner(wallet, caller);
        wallet.recordCustomerStatus(caller.customerStatus());
        limitPolicy.checkDebit(wallet, request.amount(), caller.isKycActive());

        Long merchant = ledger.systemAccountId(SystemAccount.MERCHANT_SETTLEMENT, wallet.getCurrency());
        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.PAYMENT_CAPTURE, wallet.getCurrency(), wallet.getId(), merchant, request.amount(),
                "ORDER-" + request.orderId(), request.description(), caller.actor()));

        WalletPayment payment = paymentRepository.saveAndFlush(new WalletPayment(
                request.orderId(), wallet.getId(), wallet.getUserId(), request.merchantOrgId(),
                request.amount(), wallet.getCurrency(), request.description(), posted.journalId()));

        outbox.walletEvent(EventTypes.WALLET_PAYMENT_CAPTURED, wallet.getId(), wallet.getUserId(), WalletService.payload(
                "paymentId", payment.getId(),
                "orderId", payment.getOrderId(),
                "reference", "order-" + payment.getOrderId(),
                "walletId", wallet.getId(),
                "merchantOrgId", payment.getMerchantOrgId(),
                "journalId", posted.journalId(),
                "amount", payment.getAmount(),
                "currency", payment.getCurrency()
        ));
        audit.record(caller.actor(), "PAYMENT_CAPTURE", "PAYMENT", String.valueOf(payment.getId()), AuditService.SUCCESS,
                "orderId=" + payment.getOrderId() + " amount=" + payment.getAmount());
        return PaymentResponse.from(payment, posted.balanceAfter(wallet.getId()), false);
    }

    @Transactional
    public RefundResponse refund(String orderId, AuthenticatedUser caller, RefundRequest request, String idempotencyKey) {
        WalletPayment payment = paymentRepository.lockByOrderId(orderId)
                .orElseThrow(() -> ApiException.notFound("PAYMENT_NOT_FOUND", "No payment for order " + orderId));
        requireRefundAccess(payment, caller);

        String reference = request.refundReference() == null || request.refundReference().isBlank()
                ? idempotencyKey
                : request.refundReference().trim();
        var previous = refundRepository.findByPaymentIdAndRefundReference(payment.getId(), reference);
        if (previous.isPresent()) {
            WalletRefund r = previous.get();
            if (request.amount() != null && Money.of(request.amount()).compareTo(r.getAmount()) != 0) {
                throw ApiException.conflict("REFUND_REFERENCE_REUSED", "refundReference already used with a different amount");
            }
            return toRefundResponse(r, payment, null, true);
        }

        BigDecimal amount = request.amount() == null ? payment.refundable() : Money.of(request.amount());
        if (amount.signum() <= 0) {
            throw ApiException.unprocessable("PAYMENT_FULLY_REFUNDED", "Nothing left to refund for order " + orderId);
        }
        payment.applyRefund(amount);

        Long merchant = ledger.systemAccountId(SystemAccount.MERCHANT_SETTLEMENT, payment.getCurrency());
        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.PAYMENT_REFUND, payment.getCurrency(), merchant, payment.getWalletId(), amount,
                "ORDER-" + orderId, request.reason(), caller.actor()));
        WalletRefund refund = refundRepository.saveAndFlush(
                new WalletRefund(payment.getId(), reference, amount, request.reason(), posted.journalId()));

        outbox.walletEvent(EventTypes.WALLET_REFUND_COMPLETED, payment.getWalletId(), payment.getCustomerUserId(),
                WalletService.payload(
                        "refundId", refund.getId(),
                        "paymentId", payment.getId(),
                        "orderId", orderId,
                        "walletId", payment.getWalletId(),
                        "journalId", posted.journalId(),
                        "amount", amount,
                        "refundedTotal", payment.getRefundedAmount(),
                        "currency", payment.getCurrency(),
                        "paymentStatus", payment.getStatus().name()
                ));
        audit.record(caller.actor(), "PAYMENT_REFUND", "PAYMENT", String.valueOf(payment.getId()), AuditService.SUCCESS,
                "refundId=" + refund.getId() + " amount=" + amount);
        return toRefundResponse(refund, payment, posted.balanceAfter(payment.getWalletId()), false);
    }

    /**
     * Platform refund used when commerce expired a reservation after the wallet had already captured.
     * The caller is the internal token, not a customer. Refunds stay capped at the captured amount.
     */
    @Transactional
    public RefundResponse refundAsPlatform(String orderId, String idempotencyKey) {
        AuthenticatedUser platform = new AuthenticatedUser(
                0L, null, List.of("SYSTEM"), List.of(managePermission), List.of(), AuthenticatedUser.STATUS_ACTIVE);
        return refund(orderId, platform, new RefundRequest(null, "reservation expired after capture", idempotencyKey),
                idempotencyKey);
    }

    @Transactional(readOnly = true)
    public Optional<PaymentResponse> findCaptured(String orderId) {
        return paymentRepository.findByOrderId(orderId).map(payment -> PaymentResponse.from(payment, null, true));
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(String orderId, AuthenticatedUser caller) {
        WalletPayment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> ApiException.notFound("PAYMENT_NOT_FOUND", "No payment for order " + orderId));
        requireRefundAccess(payment, caller);
        return PaymentResponse.from(payment, null, false);
    }

    private PaymentResponse replayCapture(WalletPayment payment, Long walletId, AuthenticatedUser caller, CaptureRequest request) {
        if (!payment.getCustomerUserId().equals(caller.userId())) {
            throw ApiException.conflict("ORDER_ALREADY_CAPTURED", "Order " + request.orderId() + " is already captured");
        }
        if (!payment.getWalletId().equals(walletId) || payment.getAmount().compareTo(Money.of(request.amount())) != 0) {
            throw ApiException.conflict("ORDER_ALREADY_CAPTURED",
                    "Order " + request.orderId() + " was captured with a different wallet or amount");
        }
        return PaymentResponse.from(payment, null, true);
    }

    /** Wallet owner, {@code wallet:manage}, or a merchant member of the order's merchant org. */
    private void requireRefundAccess(WalletPayment payment, AuthenticatedUser caller) {
        if (payment.getCustomerUserId().equals(caller.userId()) || access.canManage(caller)) {
            return;
        }
        if (payment.getMerchantOrgId() != null
                && caller.hasPermission(merchantPermission)
                && caller.orgIds().contains(payment.getMerchantOrgId())) {
            return;
        }
        throw ApiException.forbidden("Not allowed to access this payment");
    }

    private static RefundResponse toRefundResponse(WalletRefund r, WalletPayment p, BigDecimal balanceAfter, boolean replayed) {
        return new RefundResponse(
                r.getId(),
                p.getId(),
                p.getOrderId(),
                p.getWalletId(),
                r.getRefundReference(),
                r.getAmount(),
                p.getRefundedAmount(),
                p.refundable(),
                p.getStatus(),
                r.getJournalId(),
                balanceAfter,
                replayed,
                r.getCreatedAt()
        );
    }
}
