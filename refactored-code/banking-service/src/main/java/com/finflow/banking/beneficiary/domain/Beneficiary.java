package com.finflow.banking.beneficiary.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** A payee saved against one customer account. Transfers copy these details; they do not point here. */
@Entity
@Table(name = "beneficiaries")
public class Beneficiary {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "nickname", nullable = false, length = 40)
    private String nickname;

    @Column(name = "beneficiary_name", nullable = false, length = 100)
    private String beneficiaryName;

    @Column(name = "account_number", nullable = false, length = 18)
    private String accountNumber;

    @Column(name = "ifsc", nullable = false, length = 11)
    private String ifsc;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Beneficiary() {
    }

    public Beneficiary(Long accountId, String nickname, String beneficiaryName, String accountNumber, String ifsc,
                       Instant now) {
        this.accountId = accountId;
        this.nickname = nickname;
        this.beneficiaryName = beneficiaryName;
        this.accountNumber = accountNumber;
        this.ifsc = ifsc;
        this.createdAt = now.truncatedTo(ChronoUnit.MILLIS);
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getNickname() {
        return nickname;
    }

    public String getBeneficiaryName() {
        return beneficiaryName;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public String getIfsc() {
        return ifsc;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
