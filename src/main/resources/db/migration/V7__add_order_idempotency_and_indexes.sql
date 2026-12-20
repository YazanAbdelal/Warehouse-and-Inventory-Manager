ALTER TABLE orders
    ADD COLUMN idempotency_key VARCHAR(255);

ALTER TABLE orders
    ADD CONSTRAINT uq_orders_idempotency_key
        UNIQUE (idempotency_key);

CREATE INDEX idx_orders_status
    ON orders (status);

CREATE INDEX idx_orders_created_at
    ON orders (created_at DESC);

CREATE INDEX idx_orders_status_created_at
    ON orders (status, created_at DESC);
