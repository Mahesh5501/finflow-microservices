package com.finflow.wallet.wallet.application;

import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.security.WalletProperties;
import com.finflow.wallet.wallet.domain.Wallet;
import com.finflow.wallet.wallet.persistence.WalletRepository;
import org.springframework.stereotype.Component;

/**
 * Ownership rules (permission ≠ ownership): customers touch only their own wallets;
 * {@code wallet:manage} may read any wallet and freeze/unfreeze, but never spend a customer's money.
 */
@Component
public class WalletAccess {

    private final WalletRepository walletRepository;
    private final String managePermission;

    public WalletAccess(WalletRepository walletRepository, WalletProperties properties) {
        this.walletRepository = walletRepository;
        this.managePermission = properties.getSecurity().getManagePermission();
    }

    public Wallet require(Long walletId) {
        if (walletId == null || walletId <= 0) {
            throw new IllegalArgumentException("Wallet ID must be positive");
        }
        return walletRepository.findById(walletId)
                .filter(Wallet::isCustomer)
                .orElseThrow(() -> ApiException.notFound("WALLET_NOT_FOUND", "Wallet not found: " + walletId));
    }

    public Wallet readable(Long walletId, AuthenticatedUser caller) {
        Wallet wallet = require(walletId);
        if (!wallet.getUserId().equals(caller.userId()) && !canManage(caller)) {
            throw ApiException.forbidden("Not your wallet");
        }
        return wallet;
    }

    public void requireOwner(Wallet wallet, AuthenticatedUser caller) {
        if (!wallet.isCustomer()) {
            throw ApiException.notFound("WALLET_NOT_FOUND", "Wallet not found: " + wallet.getId());
        }
        if (!wallet.getUserId().equals(caller.userId())) {
            throw ApiException.forbidden("Not your wallet");
        }
    }

    public boolean canManage(AuthenticatedUser caller) {
        return caller.hasPermission(managePermission);
    }

    public void requireManage(AuthenticatedUser caller) {
        if (!canManage(caller)) {
            throw ApiException.forbidden("Missing required permission " + managePermission);
        }
    }
}
