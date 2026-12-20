CREATE INDEX idx_products_name
    ON products (name);

CREATE INDEX idx_inventory_warehouse_id
    ON inventory (warehouse_id);

CREATE INDEX idx_inventory_movements_inventory_created_at
    ON inventory_movements (inventory_id, created_at DESC);
