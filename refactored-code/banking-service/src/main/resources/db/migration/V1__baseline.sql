-- FinFlow account baseline schema (MySQL 8). Flyway owns the schema; JPA runs with ddl-auto=validate.
-- Money: DECIMAL(19,4); currency: CHAR(3); timestamps: DATETIME(3) stored in UTC.

CREATE TABLE accounts (
    id                      BIGINT          NOT NULL AUTO_INCREMENT,
    account_number          VARCHAR(20)     NOT NULL,
    customer_user_id        BIGINT          NULL,
    type                    VARCHAR(16)     NOT NULL,
    gl_code                 VARCHAR(40)     NULL,
    normal_balance          VARCHAR(6)      NOT NULL,
    currency                CHAR(3)         NOT NULL DEFAULT 'INR',
    status                  VARCHAR(16)     NOT NULL,
    status_reason           VARCHAR(255)    NULL,
    ledger_balance          DECIMAL(19,4)   NOT NULL DEFAULT 0,
    available_balance       DECIMAL(19,4)   NOT NULL DEFAULT 0,
    minimum_balance         DECIMAL(19,4)   NOT NULL DEFAULT 0,
    overdraft_limit         DECIMAL(19,4)   NOT NULL DEFAULT 0,
    daily_withdrawal_limit  DECIMAL(19,4)   NOT NULL DEFAULT 0,
    daily_transfer_limit    DECIMAL(19,4)   NOT NULL DEFAULT 0,
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              DATETIME(3)     NOT NULL,
    updated_at              DATETIME(3)     NOT NULL,
    closed_at               DATETIME(3)     NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_accounts_number UNIQUE (account_number),
    CONSTRAINT uk_accounts_gl_code UNIQUE (gl_code),
    CONSTRAINT ck_accounts_type CHECK (type IN ('SAVINGS', 'CURRENT', 'GL')),
    CONSTRAINT ck_accounts_status CHECK (status IN ('PENDING', 'ACTIVE', 'SUSPENDED', 'FROZEN', 'CLOSED')),
    CONSTRAINT ck_accounts_normal CHECK (normal_balance IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_accounts_limits CHECK (minimum_balance >= 0 AND overdraft_limit >= 0
        AND daily_withdrawal_limit >= 0 AND daily_transfer_limit >= 0),
    INDEX ix_accounts_customer (customer_user_id, created_at, id),
    INDEX ix_accounts_type_created (type, created_at, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE journal_entries (
    id                  VARCHAR(36)     NOT NULL,
    type                VARCHAR(40)     NOT NULL,
    reference           VARCHAR(64)     NOT NULL,
    narrative           VARCHAR(255)    NULL,
    channel             VARCHAR(32)     NOT NULL,
    currency            CHAR(3)         NOT NULL,
    total_amount        DECIMAL(19,4)   NOT NULL,
    idempotency_key     VARCHAR(64)     NULL,
    status              VARCHAR(16)     NOT NULL,
    reversal_of         VARCHAR(36)     NULL,
    reversed_by         VARCHAR(36)     NULL,
    created_by          VARCHAR(64)     NOT NULL,
    correlation_id      VARCHAR(64)     NULL,
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_journal_reversal_of UNIQUE (reversal_of),
    CONSTRAINT fk_journal_reversal_of FOREIGN KEY (reversal_of) REFERENCES journal_entries (id),
    CONSTRAINT ck_journal_status CHECK (status IN ('POSTED', 'REVERSED')),
    CONSTRAINT ck_journal_amount CHECK (total_amount > 0),
    INDEX ix_journal_reference (reference),
    INDEX ix_journal_type_created (type, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE ledger_postings (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    journal_id      VARCHAR(36)     NOT NULL,
    account_id      BIGINT          NOT NULL,
    direction       VARCHAR(6)      NOT NULL,
    amount          DECIMAL(19,4)   NOT NULL,
    balance_after   DECIMAL(19,4)   NOT NULL,
    currency        CHAR(3)         NOT NULL,
    created_at      DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_postings_journal FOREIGN KEY (journal_id) REFERENCES journal_entries (id),
    CONSTRAINT fk_postings_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT ck_postings_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_postings_amount CHECK (amount > 0),
    INDEX ix_postings_account_created (account_id, created_at, id),
    INDEX ix_postings_journal (journal_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE holds (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    account_id      BIGINT          NOT NULL,
    amount          DECIMAL(19,4)   NOT NULL,
    reason          VARCHAR(255)    NOT NULL,
    status          VARCHAR(16)     NOT NULL,
    placed_by       VARCHAR(64)     NOT NULL,
    released_by     VARCHAR(64)     NULL,
    expires_at      DATETIME(3)     NULL,
    released_at     DATETIME(3)     NULL,
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_holds_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT ck_holds_status CHECK (status IN ('ACTIVE', 'RELEASED', 'EXPIRED')),
    CONSTRAINT ck_holds_amount CHECK (amount > 0),
    INDEX ix_holds_account_status (account_id, status),
    INDEX ix_holds_status_expiry (status, expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE external_transfers (
    id                          VARCHAR(36)     NOT NULL,
    account_id                  BIGINT          NOT NULL,
    journal_id                  VARCHAR(36)     NOT NULL,
    settlement_journal_id       VARCHAR(36)     NULL,
    reversal_journal_id         VARCHAR(36)     NULL,
    beneficiary_ifsc            VARCHAR(11)     NOT NULL,
    beneficiary_account_number  VARCHAR(18)     NOT NULL,
    beneficiary_name            VARCHAR(100)    NOT NULL,
    amount                      DECIMAL(19,4)   NOT NULL,
    currency                    CHAR(3)         NOT NULL,
    status                      VARCHAR(16)     NOT NULL,
    failure_reason              VARCHAR(64)     NULL,
    rail_reference              VARCHAR(40)     NULL,
    requested_by_user_id        BIGINT          NOT NULL,
    settle_after                DATETIME(3)     NOT NULL,
    version                     BIGINT          NOT NULL DEFAULT 0,
    created_at                  DATETIME(3)     NOT NULL,
    updated_at                  DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_ext_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_ext_journal FOREIGN KEY (journal_id) REFERENCES journal_entries (id),
    CONSTRAINT uk_ext_journal UNIQUE (journal_id),
    CONSTRAINT ck_ext_status CHECK (status IN ('PENDING', 'SETTLED', 'FAILED')),
    INDEX ix_ext_status_settle (status, settle_after),
    INDEX ix_ext_account (account_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE idempotency_keys (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    idempotency_key     VARCHAR(64)     NOT NULL,
    caller              VARCHAR(64)     NOT NULL,
    operation           VARCHAR(48)     NOT NULL,
    request_hash        CHAR(64)        NOT NULL,
    response_status     INT             NOT NULL,
    response_body       MEDIUMTEXT      NOT NULL,
    created_at          DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_idempotency_caller_key UNIQUE (caller, idempotency_key),
    INDEX ix_idempotency_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE outbox_events (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    event_id            VARCHAR(36)     NOT NULL,
    topic               VARCHAR(128)    NOT NULL,
    event_type          VARCHAR(80)     NOT NULL,
    aggregate_type      VARCHAR(32)     NOT NULL,
    aggregate_id        VARCHAR(64)     NOT NULL,
    message_key         VARCHAR(64)     NOT NULL,
    payload             MEDIUMTEXT      NOT NULL,
    correlation_id      VARCHAR(64)     NULL,
    status              VARCHAR(16)     NOT NULL,
    attempts            INT             NOT NULL DEFAULT 0,
    last_error          VARCHAR(512)    NULL,
    next_attempt_at     DATETIME(3)     NOT NULL,
    created_at          DATETIME(3)     NOT NULL,
    published_at        DATETIME(3)     NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_outbox_event_id UNIQUE (event_id),
    CONSTRAINT ck_outbox_status CHECK (status IN ('NEW', 'PUBLISHED', 'FAILED')),
    INDEX ix_outbox_status_next (status, next_attempt_at, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE processed_events (
    event_id        VARCHAR(64)     NOT NULL,
    consumer        VARCHAR(64)     NOT NULL,
    processed_at    DATETIME(3)     NOT NULL,
    PRIMARY KEY (event_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE saga_requests (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    request_type        VARCHAR(32)     NOT NULL,
    request_id          VARCHAR(64)     NOT NULL,
    status              VARCHAR(16)     NOT NULL,
    account_ref         VARCHAR(32)     NULL,
    customer_user_id    BIGINT          NULL,
    amount              DECIMAL(19,4)   NULL,
    currency            CHAR(3)         NULL,
    journal_id          VARCHAR(36)     NULL,
    failure_reason      VARCHAR(64)     NULL,
    reply_event_type    VARCHAR(80)     NOT NULL,
    reply_payload       MEDIUMTEXT      NOT NULL,
    source_event_id     VARCHAR(64)     NOT NULL,
    created_at          DATETIME(3)     NOT NULL,
    updated_at          DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_saga_type_request UNIQUE (request_type, request_id),
    CONSTRAINT ck_saga_status CHECK (status IN ('COMPLETED', 'FAILED')),
    CONSTRAINT fk_saga_journal FOREIGN KEY (journal_id) REFERENCES journal_entries (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE customer_status (
    customer_user_id    BIGINT          NOT NULL,
    status              VARCHAR(32)     NOT NULL,
    source_event_id     VARCHAR(64)     NOT NULL,
    event_occurred_at   DATETIME(3)     NOT NULL,
    updated_at          DATETIME(3)     NOT NULL,
    PRIMARY KEY (customer_user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE audit_log (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    actor           VARCHAR(64)     NOT NULL,
    action          VARCHAR(64)     NOT NULL,
    resource_type   VARCHAR(32)     NOT NULL,
    resource_id     VARCHAR(64)     NULL,
    result          VARCHAR(16)     NOT NULL,
    details         VARCHAR(512)    NULL,
    correlation_id  VARCHAR(64)     NULL,
    created_at      DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT ck_audit_result CHECK (result IN ('SUCCESS', 'FAILURE')),
    INDEX ix_audit_resource (resource_type, resource_id),
    INDEX ix_audit_actor_created (actor, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
