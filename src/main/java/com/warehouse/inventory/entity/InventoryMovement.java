package com.warehouse.inventory.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "inventory_movements")
public class InventoryMovement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inventory_id", nullable = false)
    private Inventory inventory;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, length = 50)
    private InventoryMovementType movementType;

    @Column(name = "on_hand_change", nullable = false)
    private Integer onHandChange;

    @Column(name = "reserved_change", nullable = false)
    private Integer reservedChange = 0;

    @Column(nullable = false, length = 255)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected InventoryMovement() {
        // Required by JPA
    }

    public InventoryMovement(
            Inventory inventory,
            InventoryMovementType movementType,
            Integer onHandChange,
            Integer reservedChange,
            String reason
    ) {
        this.inventory = inventory;
        this.movementType = movementType;
        this.onHandChange = onHandChange;
        this.reservedChange = reservedChange;
        this.reason = reason;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    public Long getId() {
        return id;
    }

    public Inventory getInventory() {
        return inventory;
    }

    public InventoryMovementType getMovementType() {
        return movementType;
    }

    public Integer getOnHandChange() {
        return onHandChange;
    }

    public Integer getReservedChange() {
        return reservedChange;
    }

    public String getReason() {
        return reason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}