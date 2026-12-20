-- Tracking assigned when a merchant starts fulfilment, or when they complete an order
-- that was never marked in transit. The customer reads these columns on the order.

ALTER TABLE orders
    ADD COLUMN carrier VARCHAR(40) NULL,
    ADD COLUMN tracking_number VARCHAR(40) NULL,
    ADD COLUMN shipped_at DATETIME(6) NULL;
