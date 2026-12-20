-- FinFlow identity-service baseline schema (MySQL 8, schema `identity`).
-- Flyway owns the schema; Hibernate runs with ddl-auto=validate against these definitions.
-- Conventions: Instant -> DATETIME(6) in UTC, enums -> VARCHAR, booleans -> BIT(1),
-- token / identifier hashes -> VARCHAR(64) hex. No clear-text secrets or document numbers are stored.

-- ---------------------------------------------------------------------------
-- Users and platform roles
-- ---------------------------------------------------------------------------
CREATE TABLE app_user (
    user_id         BIGINT       NOT NULL AUTO_INCREMENT,
    email           VARCHAR(255) NOT NULL,
    password_hash   VARCHAR(100) NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    email_verified  BIT(1)       NOT NULL DEFAULT b'0',
    created_at      DATETIME(6)  NOT NULL,
    last_login_at   DATETIME(6)  NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_app_user PRIMARY KEY (user_id),
    CONSTRAINT uk_app_user_email UNIQUE (email)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE user_roles (
    user_role_id  BIGINT      NOT NULL AUTO_INCREMENT,
    user_id       BIGINT      NOT NULL,
    role          VARCHAR(30) NOT NULL,
    granted_by    BIGINT      NULL,
    granted_at    DATETIME(6) NOT NULL,
    CONSTRAINT pk_user_roles PRIMARY KEY (user_role_id),
    CONSTRAINT uk_user_roles_user_role UNIQUE (user_id, role),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES app_user (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_granted_by FOREIGN KEY (granted_by) REFERENCES app_user (user_id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_user_roles_role ON user_roles (role);

-- ---------------------------------------------------------------------------
-- Sessions and one-time tokens (hash only)
-- ---------------------------------------------------------------------------
CREATE TABLE refresh_token (
    token_id    BIGINT      NOT NULL AUTO_INCREMENT,
    user_id     BIGINT      NOT NULL,
    token_hash  VARCHAR(64) NOT NULL,
    family_id   VARCHAR(36) NOT NULL,
    expires_at  DATETIME(6) NOT NULL,
    used_at     DATETIME(6) NULL,
    revoked     BIT(1)      NOT NULL DEFAULT b'0',
    created_at  DATETIME(6) NOT NULL,
    CONSTRAINT pk_refresh_token PRIMARY KEY (token_id),
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_user FOREIGN KEY (user_id) REFERENCES app_user (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_refresh_token_family ON refresh_token (family_id);
CREATE INDEX idx_refresh_token_user_revoked ON refresh_token (user_id, revoked);
CREATE INDEX idx_refresh_token_expires ON refresh_token (expires_at);

CREATE TABLE password_reset_token (
    reset_id    BIGINT      NOT NULL AUTO_INCREMENT,
    user_id     BIGINT      NOT NULL,
    token_hash  VARCHAR(64) NOT NULL,
    expires_at  DATETIME(6) NOT NULL,
    used        BIT(1)      NOT NULL DEFAULT b'0',
    created_at  DATETIME(6) NOT NULL,
    CONSTRAINT pk_password_reset_token PRIMARY KEY (reset_id),
    CONSTRAINT uk_password_reset_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_password_reset_token_user FOREIGN KEY (user_id) REFERENCES app_user (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_password_reset_token_expires ON password_reset_token (expires_at);

CREATE TABLE email_verification_token (
    token_id    BIGINT      NOT NULL AUTO_INCREMENT,
    user_id     BIGINT      NOT NULL,
    token_hash  VARCHAR(64) NOT NULL,
    expires_at  DATETIME(6) NOT NULL,
    used        BIT(1)      NOT NULL DEFAULT b'0',
    created_at  DATETIME(6) NOT NULL,
    CONSTRAINT pk_email_verification_token PRIMARY KEY (token_id),
    CONSTRAINT uk_email_verification_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_email_verification_token_user FOREIGN KEY (user_id) REFERENCES app_user (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_email_verification_token_expires ON email_verification_token (expires_at);

-- ---------------------------------------------------------------------------
-- Merchant organisations
-- ---------------------------------------------------------------------------
CREATE TABLE organisation (
    org_id      BIGINT       NOT NULL AUTO_INCREMENT,
    name        VARCHAR(120) NOT NULL,
    created_at  DATETIME(6)  NOT NULL,
    CONSTRAINT pk_organisation PRIMARY KEY (org_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE membership (
    membership_id  BIGINT      NOT NULL AUTO_INCREMENT,
    user_id        BIGINT      NOT NULL,
    org_id         BIGINT      NOT NULL,
    role           VARCHAR(40) NOT NULL,
    status         VARCHAR(20) NOT NULL,
    created_at     DATETIME(6) NOT NULL,
    CONSTRAINT pk_membership PRIMARY KEY (membership_id),
    CONSTRAINT uk_membership_user_org UNIQUE (user_id, org_id),
    CONSTRAINT fk_membership_user FOREIGN KEY (user_id) REFERENCES app_user (user_id),
    CONSTRAINT fk_membership_org FOREIGN KEY (org_id) REFERENCES organisation (org_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_membership_org_status ON membership (org_id, status, role);
CREATE INDEX idx_membership_user_status ON membership (user_id, status);

CREATE TABLE org_invite_token (
    invite_id   BIGINT       NOT NULL AUTO_INCREMENT,
    org_id      BIGINT       NOT NULL,
    email       VARCHAR(255) NOT NULL,
    role        VARCHAR(40)  NOT NULL,
    token_hash  VARCHAR(64)  NOT NULL,
    expires_at  DATETIME(6)  NOT NULL,
    used        BIT(1)       NOT NULL DEFAULT b'0',
    created_at  DATETIME(6)  NOT NULL,
    CONSTRAINT pk_org_invite_token PRIMARY KEY (invite_id),
    CONSTRAINT uk_org_invite_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_org_invite_token_org FOREIGN KEY (org_id) REFERENCES organisation (org_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_org_invite_token_org_email ON org_invite_token (org_id, email, used);
CREATE INDEX idx_org_invite_token_expires ON org_invite_token (expires_at);

-- ---------------------------------------------------------------------------
-- Audit (append-only; no FK so audit rows survive user deletion; details never hold PII)
-- ---------------------------------------------------------------------------
CREATE TABLE audit_log (
    audit_id        BIGINT       NOT NULL AUTO_INCREMENT,
    actor_user_id   BIGINT       NULL,
    org_id          BIGINT       NULL,
    action          VARCHAR(64)  NOT NULL,
    resource_type   VARCHAR(64)  NOT NULL,
    resource_id     VARCHAR(64)  NULL,
    result          VARCHAR(20)  NOT NULL,
    details         VARCHAR(512) NULL,
    correlation_id  VARCHAR(64)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    CONSTRAINT pk_audit_log PRIMARY KEY (audit_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_audit_log_created ON audit_log (created_at, audit_id);
CREATE INDEX idx_audit_log_org_created ON audit_log (org_id, created_at);
CREATE INDEX idx_audit_log_actor ON audit_log (actor_user_id);
CREATE INDEX idx_audit_log_action ON audit_log (action);

-- ---------------------------------------------------------------------------
-- Customer profile and KYC
-- ---------------------------------------------------------------------------
CREATE TABLE customer_profile (
    customer_id        BIGINT       NOT NULL AUTO_INCREMENT,
    user_id            BIGINT       NOT NULL,
    full_name          VARCHAR(150) NULL,
    date_of_birth      DATE         NULL,
    phone              VARCHAR(20)  NULL,
    address_line1      VARCHAR(200) NULL,
    address_line2      VARCHAR(200) NULL,
    city               VARCHAR(100) NULL,
    state              VARCHAR(100) NULL,
    postal_code        VARCHAR(20)  NULL,
    country            VARCHAR(2)   NULL,
    tax_id_hash        VARCHAR(64)  NULL,
    tax_id_last4       VARCHAR(4)   NULL,
    status             VARCHAR(20)  NOT NULL,
    status_reason      VARCHAR(255) NULL,
    status_changed_at  DATETIME(6)  NULL,
    kyc_status         VARCHAR(20)  NOT NULL,
    created_at         DATETIME(6)  NOT NULL,
    updated_at         DATETIME(6)  NOT NULL,
    version            BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_customer_profile PRIMARY KEY (customer_id),
    CONSTRAINT uk_customer_profile_user UNIQUE (user_id),
    CONSTRAINT fk_customer_profile_user FOREIGN KEY (user_id) REFERENCES app_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_customer_profile_created ON customer_profile (created_at, customer_id);
CREATE INDEX idx_customer_profile_status_created ON customer_profile (status, created_at, customer_id);
CREATE INDEX idx_customer_profile_tax_id_hash ON customer_profile (tax_id_hash);

CREATE TABLE kyc_submission (
    submission_id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id                BIGINT       NOT NULL,
    document_type          VARCHAR(30)  NOT NULL,
    document_number_hash   VARCHAR(64)  NOT NULL,
    document_number_last4  VARCHAR(4)   NOT NULL,
    status                 VARCHAR(20)  NOT NULL,
    reviewed_by            BIGINT       NULL,
    reviewed_at            DATETIME(6)  NULL,
    rejection_reason       VARCHAR(255) NULL,
    created_at             DATETIME(6)  NOT NULL,
    version                BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_kyc_submission PRIMARY KEY (submission_id),
    CONSTRAINT fk_kyc_submission_user FOREIGN KEY (user_id) REFERENCES app_user (user_id),
    CONSTRAINT fk_kyc_submission_reviewer FOREIGN KEY (reviewed_by) REFERENCES app_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_kyc_submission_status_created ON kyc_submission (status, created_at, submission_id);
CREATE INDEX idx_kyc_submission_user_created ON kyc_submission (user_id, created_at);
CREATE INDEX idx_kyc_submission_doc_hash ON kyc_submission (document_number_hash);

CREATE TABLE kyc_document (
    document_id    BIGINT       NOT NULL AUTO_INCREMENT,
    submission_id  BIGINT       NOT NULL,
    user_id        BIGINT       NOT NULL,
    content_type   VARCHAR(100) NOT NULL,
    size_bytes     BIGINT       NOT NULL,
    sha256         VARCHAR(64)  NOT NULL,
    storage_key    VARCHAR(255) NOT NULL,
    created_at     DATETIME(6)  NOT NULL,
    CONSTRAINT pk_kyc_document PRIMARY KEY (document_id),
    CONSTRAINT uk_kyc_document_storage_key UNIQUE (storage_key),
    CONSTRAINT fk_kyc_document_submission FOREIGN KEY (submission_id) REFERENCES kyc_submission (submission_id),
    CONSTRAINT fk_kyc_document_user FOREIGN KEY (user_id) REFERENCES app_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_kyc_document_submission ON kyc_document (submission_id);

-- ---------------------------------------------------------------------------
-- Transactional outbox -> Kafka topic identity.events
-- ---------------------------------------------------------------------------
CREATE TABLE outbox_events (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    event_id         VARCHAR(36)  NOT NULL,
    event_type       VARCHAR(100) NOT NULL,
    topic            VARCHAR(100) NOT NULL,
    aggregate_type   VARCHAR(50)  NOT NULL,
    aggregate_id     VARCHAR(64)  NOT NULL,
    correlation_id   VARCHAR(64)  NULL,
    payload          TEXT         NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    attempts         INT          NOT NULL DEFAULT 0,
    last_error       VARCHAR(500) NULL,
    next_attempt_at  DATETIME(6)  NOT NULL,
    created_at       DATETIME(6)  NOT NULL,
    published_at     DATETIME(6)  NULL,
    CONSTRAINT pk_outbox_events PRIMARY KEY (id),
    CONSTRAINT uk_outbox_events_event_id UNIQUE (event_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX idx_outbox_events_status_next ON outbox_events (status, next_attempt_at, id);
CREATE INDEX idx_outbox_events_aggregate ON outbox_events (aggregate_id, status, id);
