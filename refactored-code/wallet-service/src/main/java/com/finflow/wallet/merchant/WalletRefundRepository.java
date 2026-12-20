package com.finflow.wallet.merchant;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WalletRefundRepository extends JpaRepository<WalletRefund, Long> {

    Optional<WalletRefund> findByPaymentIdAndRefundReference(Long paymentId, String refundReference);

    List<WalletRefund> findByPaymentIdOrderByIdAsc(Long paymentId);
}
