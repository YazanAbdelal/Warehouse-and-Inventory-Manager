CREATE TABLE inventory_movements
(
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,

    inventory_id    BIGINT       NOT NULL,

    movement_type   VARCHAR(50)  NOT NULL,

    on_hand_change  INTEGER      NOT NULL,
    reserved_change INTEGER      NOT NULL DEFAULT 0,

    reason          VARCHAR(255) NOT NULL,

    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_movement_inventory
        FOREIGN KEY (inventory_id)
            REFERENCES inventory (id),

    CONSTRAINT chk_movement_type
        CHECK (movement_type IN (
                                 'STOCK_RECEIVED',
                                 'STOCK_ADJUSTED',
                                 'STOCK_RESERVED',
                                 'RESERVATION_RELEASED',
                                 'STOCK_DISPATCHED'
            )),

    CONSTRAINT chk_movement_not_empty
        CHECK (on_hand_change <> 0 OR reserved_change <> 0)
);