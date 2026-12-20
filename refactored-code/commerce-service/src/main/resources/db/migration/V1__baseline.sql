-- commerce-service baseline schema (MySQL 8, schema `commerce`).
-- Must match the JPA mappings exactly: spring.jpa.hibernate.ddl-auto=validate.
-- Money is DECIMAL(19,4); instants are UTC DATETIME(6); enums are VARCHAR.

CREATE TABLE categories (
    category_id     BIGINT       NOT NULL AUTO_INCREMENT,
    organisation_id BIGINT       NOT NULL,
    name            VARCHAR(120) NOT NULL,
    slug            VARCHAR(140) NOT NULL,
    PRIMARY KEY (category_id),
    CONSTRAINT uk_category_org_slug UNIQUE (organisation_id, slug)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE products (
    product_id         BIGINT         NOT NULL AUTO_INCREMENT,
    organisation_id    BIGINT         NOT NULL,
    category_id        BIGINT         NULL,
    name               VARCHAR(200)   NOT NULL,
    unit_price         DECIMAL(19, 4) NOT NULL,
    available_quantity INT            NOT NULL,
    status             VARCHAR(20)    NOT NULL,
    version            BIGINT         NULL,
    PRIMARY KEY (product_id),
    KEY idx_products_org_status (organisation_id, status),
    KEY idx_products_category (category_id),
    CONSTRAINT fk_products_category FOREIGN KEY (category_id) REFERENCES categories (category_id),
    CONSTRAINT ck_products_qty CHECK (available_quantity >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE coupons (
    coupon_id       BIGINT        NOT NULL AUTO_INCREMENT,
    organisation_id BIGINT        NOT NULL,
    code            VARCHAR(40)   NOT NULL,
    percent_off     DECIMAL(5, 2) NOT NULL,
    active          BIT(1)        NOT NULL,
    expires_at      DATETIME(6)   NULL,
    PRIMARY KEY (coupon_id),
    CONSTRAINT uk_coupon_org_code UNIQUE (organisation_id, code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE carts (
    cart_id          BIGINT      NOT NULL AUTO_INCREMENT,
    customer_user_id BIGINT      NOT NULL,
    organisation_id  BIGINT      NOT NULL,
    updated_at       DATETIME(6) NOT NULL,
    version          BIGINT      NULL,
    PRIMARY KEY (cart_id),
    CONSTRAINT uk_cart_user_org UNIQUE (customer_user_id, organisation_id),
    KEY idx_carts_updated_at (updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE cart_items (
    cart_item_id BIGINT NOT NULL AUTO_INCREMENT,
    cart_id      BIGINT NOT NULL,
    product_id   BIGINT NOT NULL,
    quantity     INT    NOT NULL,
    PRIMARY KEY (cart_item_id),
    CONSTRAINT uk_cart_item_product UNIQUE (cart_id, product_id),
    CONSTRAINT fk_cart_items_cart FOREIGN KEY (cart_id) REFERENCES carts (cart_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE orders (
    order_id               BIGINT         NOT NULL AUTO_INCREMENT,
    organisation_id        BIGINT         NOT NULL,
    customer_user_id       BIGINT         NOT NULL,
    order_number           VARCHAR(40)    NOT NULL,
    status                 VARCHAR(30)    NOT NULL,
    total_amount           DECIMAL(19, 4) NOT NULL,
    currency_code          CHAR(3)        NOT NULL,
    discount_amount        DECIMAL(19, 4) NOT NULL,
    coupon_code            VARCHAR(40)    NULL,
    ship_line1             VARCHAR(200)   NULL,
    ship_line2             VARCHAR(200)   NULL,
    ship_city              VARCHAR(100)   NULL,
    ship_state             VARCHAR(100)   NULL,
    ship_postal_code       VARCHAR(20)    NULL,
    ship_country           VARCHAR(2)     NULL,
    payment_wallet_id      BIGINT         NULL,
    payment_transaction_id BIGINT         NULL,
    created_at             DATETIME(6)    NOT NULL,
    version                BIGINT         NULL,
    PRIMARY KEY (order_id),
    CONSTRAINT uk_orders_order_number UNIQUE (order_number),
    KEY idx_orders_customer_created (customer_user_id, created_at, order_id),
    KEY idx_orders_org_created (organisation_id, created_at, order_id),
    KEY idx_orders_status_created (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE order_items (
    order_item_id         BIGINT         NOT NULL AUTO_INCREMENT,
    order_id              BIGINT         NOT NULL,
    product_id            BIGINT         NOT NULL,
    product_name_snapshot VARCHAR(200)   NOT NULL,
    unit_price_snapshot   DECIMAL(19, 4) NOT NULL,
    quantity              INT            NOT NULL,
    PRIMARY KEY (order_item_id),
    KEY idx_order_items_order (order_id),
    CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES orders (order_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE idempotency_keys (
    idempotency_key  VARCHAR(100) NOT NULL,
    organisation_id  BIGINT       NOT NULL,
    customer_user_id BIGINT       NOT NULL,
    order_id         BIGINT       NOT NULL,
    request_hash     VARCHAR(64)  NOT NULL,
    created_at       DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (idempotency_key),
    KEY idx_idempotency_order (order_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE payment_outbox (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    order_id     BIGINT       NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    attempts     INT          NOT NULL,
    last_error   VARCHAR(500) NULL,
    sandbox_hint VARCHAR(20)  NULL,
    created_at   DATETIME(6)  NOT NULL,
    updated_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_outbox_order UNIQUE (order_id),
    KEY idx_payment_outbox_status (status, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE return_requests (
    return_id        BIGINT       NOT NULL AUTO_INCREMENT,
    order_id         BIGINT       NOT NULL,
    customer_user_id BIGINT       NOT NULL,
    reason           VARCHAR(500) NOT NULL,
    status           VARCHAR(30)  NOT NULL,
    created_at       DATETIME(6)  NOT NULL,
    version          BIGINT       NULL,
    PRIMARY KEY (return_id),
    KEY idx_returns_order (order_id),
    KEY idx_returns_customer (customer_user_id, created_at),
    CONSTRAINT fk_returns_order FOREIGN KEY (order_id) REFERENCES orders (order_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Transactional outbox for commerce.events; payload holds the full blueprint envelope JSON.
CREATE TABLE domain_event_outbox (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    event_id        VARCHAR(36)  NOT NULL,
    event_type      VARCHAR(64)  NOT NULL,
    aggregate_type  VARCHAR(32)  NOT NULL,
    aggregate_key   VARCHAR(64)  NOT NULL,
    correlation_id  VARCHAR(64)  NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    attempts        INT          NOT NULL,
    last_error      VARCHAR(500) NULL,
    created_at      DATETIME(6)  NOT NULL,
    next_attempt_at DATETIME(6)  NOT NULL,
    published_at    DATETIME(6)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_domain_event_outbox_event_id UNIQUE (event_id),
    KEY idx_domain_event_outbox_due (status, next_attempt_at),
    KEY idx_domain_event_outbox_aggregate (aggregate_key, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE audit_log (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    actor          VARCHAR(64)  NOT NULL,
    action         VARCHAR(64)  NOT NULL,
    resource_type  VARCHAR(32)  NOT NULL,
    resource_id    VARCHAR(64)  NOT NULL,
    result         VARCHAR(16)  NOT NULL,
    details        VARCHAR(500) NULL,
    correlation_id VARCHAR(64)  NULL,
    created_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_audit_resource (resource_type, resource_id, id),
    KEY idx_audit_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
