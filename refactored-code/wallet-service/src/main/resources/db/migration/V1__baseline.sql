-- FinFlow wallet-service baseline schema (MySQL 8, schema `wallet`).
-- Money: DECIMAL(19,4). Postings are append-only; corrections are new journals.

CREATE TABLE wallet_accounts (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    account_type     VARCHAR(16)  NOT NULL,
    system_code      VARCHAR(32)  NULL,
    user_id          BIGINT       NULL,
    currency         CHAR(3)      NOT NULL,
    normal_side      VARCHAR(6)   NOT NULL,
    allow_negative   BOOLEAN      NOT NULL,
    status           VARCHAR(16)  NOT NULL,
    balance          DECIMAL(19,4) NOT NULL DEFAULT 0,
    customer_status  VARCHAR(32)  NULL,
    frozen_reason    VARCHAR(255) NULL,
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       DATETIME(6)  NOT NULL,
    updated_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_wallet_accounts_user_currency UNIQUE (user_id, currency),
    CONSTRAINT uk_wallet_accounts_system_currency UNIQUE (system_code, currency),
    CONSTRAINT ck_wallet_accounts_type CHECK (account_type IN ('CUSTOMER', 'SYSTEM')),
    CONSTRAINT ck_wallet_accounts_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    CONSTRAINT ck_wallet_accounts_side CHECK (normal_side IN ('DEBIT', 'CREDIT'))
) ENGINE = InnoDB;

CREATE INDEX ix_wallet_accounts_user ON wallet_accounts (user_id);

CREATE TABLE wallet_journal (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    journal_type    VARCHAR(40)  NOT NULL,
    reference       VARCHAR(128) NULL,
    description     VARCHAR(255) NULL,
    currency        CHAR(3)      NOT NULL,
    total_amount    DECIMAL(19,4) NOT NULL,
    initiated_by    VARCHAR(64)  NULL,
    correlation_id  VARCHAR(64)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB;

CREATE INDEX ix_wallet_journal_reference ON wallet_journal (reference);

CREATE TABLE wallet_postings (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    journal_id     BIGINT       NOT NULL,
    account_id     BIGINT       NOT NULL,
    direction      VARCHAR(6)   NOT NULL,
    amount         DECIMAL(19,4) NOT NULL,
    balance_after  DECIMAL(19,4) NOT NULL,
    currency       CHAR(3)      NOT NULL,
    created_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_wallet_postings_journal FOREIGN KEY (journal_id) REFERENCES wallet_journal (id),
    CONSTRAINT fk_wallet_postings_account FOREIGN KEY (account_id) REFERENCES wallet_accounts (id),
    CONSTRAINT ck_wallet_postings_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_wallet_postings_amount CHECK (amount > 0)
) ENGINE = InnoDB;

CREATE INDEX ix_wallet_postings_account_created ON wallet_postings (account_id, created_at, id);
CREATE INDEX ix_wallet_postings_journal ON wallet_postings (journal_id);

CREATE TABLE wallet_payments (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    order_id           VARCHAR(64)  NOT NULL,
    wallet_id          BIGINT       NOT NULL,
    customer_user_id   BIGINT       NOT NULL,
    merchant_org_id    BIGINT       NULL,
    amount             DECIMAL(19,4) NOT NULL,
    refunded_amount    DECIMAL(19,4) NOT NULL DEFAULT 0,
    currency           CHAR(3)      NOT NULL,
    status             VARCHAR(24)  NOT NULL,
    description        VARCHAR(255) NULL,
    capture_journal_id BIGINT       NOT NULL,
    version            BIGINT       NOT NULL DEFAULT 0,
    created_at         DATETIME(6)  NOT NULL,
    updated_at         DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_wallet_payments_order UNIQUE (order_id),
    CONSTRAINT fk_wallet_payments_wallet FOREIGN KEY (wallet_id) REFERENCES wallet_accounts (id),
    CONSTRAINT ck_wallet_payments_refund_cap CHECK (refunded_amount <= amount)
) ENGINE = InnoDB;

CREATE TABLE wallet_refunds (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    payment_id        BIGINT       NOT NULL,
    refund_reference  VARCHAR(64)  NOT NULL,
    amount            DECIMAL(19,4) NOT NULL,
    reason            VARCHAR(255) NULL,
    journal_id        BIGINT       NOT NULL,
    created_at        DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_wallet_refunds_reference UNIQUE (payment_id, refund_reference),
    CONSTRAINT fk_wallet_refunds_payment FOREIGN KEY (payment_id) REFERENCES wallet_payments (id)
) ENGINE = InnoDB;

CREATE TABLE bank_transfer_sagas (
    id                VARCHAR(36)  NOT NULL,
    saga_type         VARCHAR(16)  NOT NULL,
    wallet_id         BIGINT       NOT NULL,
    customer_user_id  BIGINT       NOT NULL,
    bank_account_id   VARCHAR(64)  NOT NULL,
    amount            DECIMAL(19,4) NOT NULL,
    currency          CHAR(3)      NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    failure_reason    VARCHAR(255) NULL,
    hold_journal_id   BIGINT       NULL,
    final_journal_id  BIGINT       NULL,
    publish_attempts  INT          NOT NULL DEFAULT 0,
    last_published_at DATETIME(6)  NOT NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        DATETIME(6)  NOT NULL,
    updated_at        DATETIME(6)  NOT NULL,
    completed_at      DATETIME(6)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_bank_transfer_sagas_wallet FOREIGN KEY (wallet_id) REFERENCES wallet_accounts (id),
    CONSTRAINT ck_bank_transfer_sagas_type CHECK (saga_type IN ('LOAD', 'UNLOAD')),
    CONSTRAINT ck_bank_transfer_sagas_status CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED', 'COMPENSATED'))
) ENGINE = InnoDB;

CREATE INDEX ix_bank_transfer_sagas_status_published ON bank_transfer_sagas (status, last_published_at);
CREATE INDEX ix_bank_transfer_sagas_wallet ON bank_transfer_sagas (wallet_id, created_at);

CREATE TABLE idempotency_keys (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    caller           VARCHAR(64)  NOT NULL,
    idempotency_key  VARCHAR(64)  NOT NULL,
    request_hash     CHAR(64)     NOT NULL,
    response_status  INT          NULL,
    response_body    MEDIUMTEXT   NULL,
    created_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_idempotency_keys_caller_key UNIQUE (caller, idempotency_key)
) ENGINE = InnoDB;

CREATE TABLE outbox_events (
    id              VARCHAR(36)  NOT NULL,
    topic           VARCHAR(128) NOT NULL,
    message_key     VARCHAR(128) NOT NULL,
    event_type      VARCHAR(80)  NOT NULL,
    aggregate_type  VARCHAR(40)  NOT NULL,
    aggregate_id    VARCHAR(64)  NOT NULL,
    correlation_id  VARCHAR(64)  NULL,
    payload         MEDIUMTEXT   NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    last_error      VARCHAR(500) NULL,
    next_attempt_at DATETIME(6)  NOT NULL,
    created_at      DATETIME(6)  NOT NULL,
    published_at    DATETIME(6)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT ck_outbox_events_status CHECK (status IN ('NEW', 'PUBLISHED', 'FAILED'))
) ENGINE = InnoDB;

CREATE INDEX ix_outbox_events_status_next ON outbox_events (status, next_attempt_at, created_at);

CREATE TABLE processed_events (
    event_id      VARCHAR(64)  NOT NULL,
    consumer      VARCHAR(100) NOT NULL,
    processed_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (event_id)
) ENGINE = InnoDB;

CREATE TABLE audit_log (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    actor           VARCHAR(64)  NOT NULL,
    action          VARCHAR(64)  NOT NULL,
    resource_type   VARCHAR(40)  NOT NULL,
    resource_id     VARCHAR(64)  NULL,
    result          VARCHAR(16)  NOT NULL,
    details         VARCHAR(500) NULL,
    correlation_id  VARCHAR(64)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB;

CREATE INDEX ix_audit_log_resource ON audit_log (resource_type, resource_id, created_at);
CREATE INDEX ix_audit_log_actor ON audit_log (actor, created_at);

-- System (platform) accounts per supported currency.
-- DEBIT-normal: receivables from PG / bank. CREDIT-normal: amounts owed to merchants, held for unload, fee income.
INSERT INTO wallet_accounts (account_type, system_code, user_id, currency, normal_side, allow_negative, status, balance, version, created_at, updated_at)
SELECT 'SYSTEM', s.code, NULL, c.currency, s.side, TRUE, 'ACTIVE', 0, 0, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)
FROM (
    SELECT 'TOPUP_CLEARING' AS code, 'DEBIT' AS side
    UNION ALL SELECT 'BANK_SETTLEMENT', 'DEBIT'
    UNION ALL SELECT 'MERCHANT_SETTLEMENT', 'CREDIT'
    UNION ALL SELECT 'PENDING_UNLOAD', 'CREDIT'
    UNION ALL SELECT 'FEES', 'CREDIT'
) s
CROSS JOIN (
    SELECT 'INR' AS currency
    UNION ALL SELECT 'USD'
    UNION ALL SELECT 'EUR'
    UNION ALL SELECT 'GBP'
) c;
