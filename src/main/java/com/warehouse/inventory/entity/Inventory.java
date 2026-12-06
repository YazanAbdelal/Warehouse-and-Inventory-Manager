package com.warehouse.inventory.entity;

import jakarta.persistence.*;
import com.warehouse.product.entity.Product;
import com.warehouse.warehouse.entity.Warehouse;

@Entity
@Table(
        name = "inventory",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_inventory_product_warehouse",
                        columnNames = {"product_id", "warehouse_id"}
                )
        }
)
public class Inventory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @Column(name = "on_hand", nullable = false)
    private Integer onHand;

    @Column(nullable = false)
    private Integer reserved = 0;

    @Version
    private Long version;

    protected Inventory() {
        // Required by JPA
    }

    public Inventory(Product product, Warehouse warehouse, Integer onHand) {
        this.product = product;
        this.warehouse = warehouse;
        this.onHand = onHand;
        this.reserved = 0;
    }

    public Long getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public Warehouse getWarehouse() {
        return warehouse;
    }

    public Integer getOnHand() {
        return onHand;
    }

    public Integer getReserved() {
        return reserved;
    }

    public Long getVersion() {
        return version;
    }

    public void setOnHand(Integer onHand) {
        this.onHand = onHand;
    }

    public void setReserved(Integer reserved) {
        this.reserved = reserved;
    }

    public Integer getAvailable() {
        return onHand - reserved;
    }
}