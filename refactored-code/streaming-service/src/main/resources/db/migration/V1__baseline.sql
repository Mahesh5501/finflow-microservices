CREATE TABLE videos (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    owner_user_id   BIGINT        NOT NULL,
    title           VARCHAR(140)  NOT NULL,
    description     VARCHAR(2000) NULL,
    status          VARCHAR(16)   NOT NULL,
    object_key      VARCHAR(200)  NOT NULL,
    content_type    VARCHAR(100)  NOT NULL,
    size_bytes      BIGINT        NOT NULL,
    view_count      BIGINT        NOT NULL,
    created_at      DATETIME(3)   NOT NULL,
    published_at    DATETIME(3)   NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_videos_object_key UNIQUE (object_key),
    CONSTRAINT ck_videos_status CHECK (status IN ('DRAFT', 'PUBLISHED')),
    INDEX ix_videos_status_title (status, title)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
