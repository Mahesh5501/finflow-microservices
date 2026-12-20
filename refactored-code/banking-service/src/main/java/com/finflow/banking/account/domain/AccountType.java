package com.finflow.banking.account.domain;

public enum AccountType {
    SAVINGS("50"),
    CURRENT("60"),
    GL("90");

    private final String numberPrefix;

    AccountType(String numberPrefix) {
        this.numberPrefix = numberPrefix;
    }

    public String numberPrefix() {
        return numberPrefix;
    }
}
