CREATE TABLE inventory
(
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,

    product_id   BIGINT  NOT NULL,
    warehouse_id BIGINT  NOT NULL,

    on_hand      INTEGER NOT NULL,
    reserved     INTEGER NOT NULL DEFAULT 0,

    version      BIGINT  NOT NULL DEFAULT 0,

    CONSTRAINT fk_inventory_product
        FOREIGN KEY (product_id)
            REFERENCES products (id),

    CONSTRAINT fk_inventory_warehouse
        FOREIGN KEY (warehouse_id)
            REFERENCES warehouses (id),

    CONSTRAINT uq_inventory_product_warehouse
        UNIQUE (product_id, warehouse_id),

    CONSTRAINT chk_inventory_on_hand_non_negative
        CHECK (on_hand >= 0),

    CONSTRAINT chk_inventory_reserved_non_negative
        CHECK (reserved >= 0),

    CONSTRAINT chk_inventory_reserved_not_above_on_hand
        CHECK (reserved <= on_hand)
);