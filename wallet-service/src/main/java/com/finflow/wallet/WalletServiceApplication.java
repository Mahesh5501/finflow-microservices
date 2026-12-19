package com.finflow.wallet;

import com.finflow.wallet.security.WalletProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * FinFlow <b>wallet-service</b>: double-entry wallet ledger, SIMULATED top-up provider, P2P, merchant payments
 * and refunds for commerce, KYC-aware limits, freeze, bank↔wallet saga with core-banking, transactional outbox.
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableConfigurationProperties(WalletProperties.class)
@EnableScheduling
public class WalletServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(WalletServiceApplication.class, args);
    }
}
