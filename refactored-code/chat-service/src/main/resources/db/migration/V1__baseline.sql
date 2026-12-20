CREATE TABLE conversations (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    direct_key  VARCHAR(64)  NOT NULL,
    created_at  DATETIME(3)  NOT NULL,
    updated_at  DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_conversations_direct_key UNIQUE (direct_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE conversation_members (
    conversation_id       BIGINT NOT NULL,
    user_id               BIGINT NOT NULL,
    last_read_message_id  BIGINT NULL,
    PRIMARY KEY (conversation_id, user_id),
    CONSTRAINT fk_members_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id),
    INDEX ix_members_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE messages (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    conversation_id    BIGINT        NOT NULL,
    sender_user_id     BIGINT        NOT NULL,
    client_message_id  VARCHAR(64)   NULL,
    body               VARCHAR(4000) NOT NULL,
    created_at         DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_messages_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id),
    CONSTRAINT uk_messages_sender_client UNIQUE (sender_user_id, client_message_id),
    INDEX ix_messages_conversation (conversation_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
