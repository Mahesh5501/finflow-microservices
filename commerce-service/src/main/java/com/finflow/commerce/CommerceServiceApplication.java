package com.finflow.commerce;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Main entry point for Commerce Service.
 *
 * Commerce owns catalogue, cart, stock and orders. It does not own wallet balances.
 * Domain-event outbox relay runs on a schedule when the process is up.
 */
@SpringBootApplication
@EnableScheduling
public class CommerceServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CommerceServiceApplication.class, args);
    }
}
