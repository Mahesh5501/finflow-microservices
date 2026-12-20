package com.finflow.credit.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

@Configuration
public class ClockConfig {

    /** Business clock: billing cycles, due dates and EMI dates are evaluated in the business zone (Asia/Kolkata). */
    @Bean
    public Clock clock(CreditProperties properties) {
        return Clock.system(ZoneId.of(properties.zone()));
    }
}
