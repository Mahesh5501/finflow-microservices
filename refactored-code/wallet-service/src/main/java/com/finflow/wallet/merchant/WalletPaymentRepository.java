package com.finflow.wallet.merchant;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface WalletPaymentRepository extends JpaRepository<WalletPayment, Long> {

    Optional<WalletPayment> findByOrderId(String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from WalletPayment p where p.orderId = :orderId")
    Optional<WalletPayment> lockByOrderId(String orderId);
}
