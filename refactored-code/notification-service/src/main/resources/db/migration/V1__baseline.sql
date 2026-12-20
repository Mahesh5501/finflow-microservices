-- notification-service baseline schema (Flyway owns DDL; Hibernate runs ddl-auto=validate)

CREATE TABLE notifications (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    event_id         VARCHAR(64)   NOT NULL,
    event_type       VARCHAR(80)   NOT NULL,
    category         VARCHAR(20)   NOT NULL,
    channel          VARCHAR(10)   NOT NULL,
    customer_user_id BIGINT        NOT NULL,
    dedupe_key       VARCHAR(120)  NOT NULL,
    subject          VARCHAR(200)  NOT NULL,
    body             VARCHAR(2000) NOT NULL,
    status           VARCHAR(10)   NOT NULL,
    attempts         INT           NOT NULL DEFAULT 0,
    last_error       VARCHAR(500)  NULL,
    next_attempt_at  DATETIME(6)   NULL,
    sent_at          DATETIME(6)   NULL,
    read_at          DATETIME(6)   NULL,
    correlation_id   VARCHAR(64)   NULL,
    source_topic     VARCHAR(64)   NULL,
    created_at       DATETIME(6)   NOT NULL,
    updated_at       DATETIME(6)   NOT NULL,
    version          BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_notifications_dedupe UNIQUE (dedupe_key),
    INDEX idx_notifications_inbox (customer_user_id, channel, created_at, id),
    INDEX idx_notifications_unread (customer_user_id, channel, read_at),
    INDEX idx_notifications_dispatch (status, next_attempt_at),
    INDEX idx_notifications_event (event_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE processed_events (
    event_id     VARCHAR(64) NOT NULL,
    consumer     VARCHAR(64) NOT NULL,
    event_type   VARCHAR(80) NULL,
    topic        VARCHAR(64) NULL,
    processed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (event_id, consumer)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE recipient_contacts (
    customer_user_id BIGINT       NOT NULL,
    email            VARCHAR(254) NULL,
    phone            VARCHAR(20)  NULL,
    full_name        VARCHAR(150) NULL,
    updated_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (customer_user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE notification_preferences (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    customer_user_id BIGINT      NOT NULL,
    channel          VARCHAR(10) NOT NULL,
    category         VARCHAR(20) NOT NULL,
    enabled          BOOLEAN     NOT NULL,
    updated_at       DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_preferences_user_channel_category UNIQUE (customer_user_id, channel, category)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE sms_outbox (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    notification_id     BIGINT       NOT NULL,
    customer_user_id    BIGINT       NOT NULL,
    phone_masked        VARCHAR(20)  NOT NULL,
    message             VARCHAR(500) NOT NULL,
    provider            VARCHAR(30)  NOT NULL,
    provider_message_id VARCHAR(64)  NOT NULL,
    status              VARCHAR(20)  NOT NULL,
    created_at          DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_sms_outbox_notification (notification_id),
    INDEX idx_sms_outbox_user (customer_user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE audit_log (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    actor_user_id  BIGINT       NULL,
    action         VARCHAR(60)  NOT NULL,
    resource       VARCHAR(120) NOT NULL,
    result         VARCHAR(20)  NOT NULL,
    correlation_id VARCHAR(64)  NULL,
    created_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_audit_log_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
