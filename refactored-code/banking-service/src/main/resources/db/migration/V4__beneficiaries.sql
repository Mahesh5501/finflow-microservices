-- Saved payees for a customer account. Paying a payee reuses the external-transfer rail;
-- the transfer row keeps its own copy of the name, IFSC and account number.

CREATE TABLE beneficiaries (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    account_id       BIGINT       NOT NULL,
    nickname         VARCHAR(40)  NOT NULL,
    beneficiary_name VARCHAR(100) NOT NULL,
    account_number   VARCHAR(18)  NOT NULL,
    ifsc             VARCHAR(11)  NOT NULL,
    created_at       DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_beneficiaries_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT uk_beneficiaries_account_payee UNIQUE (account_id, ifsc, account_number),
    CONSTRAINT uk_beneficiaries_account_nickname UNIQUE (account_id, nickname),
    INDEX ix_beneficiaries_account (account_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
