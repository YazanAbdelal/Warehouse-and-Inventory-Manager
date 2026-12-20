ALTER TABLE orders
    ADD COLUMN request_hash VARCHAR(64);

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_request_hash_length
        CHECK (request_hash IS NULL OR LENGTH(request_hash) = 64);
