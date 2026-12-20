package com.warehouse.inventory.repository;

import com.warehouse.inventory.entity.InventoryMovement;
import com.warehouse.inventory.entity.InventoryMovementType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InventoryMovementRepository
        extends JpaRepository<InventoryMovement, Long> {

    List<InventoryMovement> findAllByInventoryIdOrderByCreatedAtDesc(
            Long inventoryId
    );

    @EntityGraph(attributePaths = "inventory")
    Page<InventoryMovement> findByInventoryId(
            Long inventoryId,
            Pageable pageable
    );

    @EntityGraph(attributePaths = "inventory")
    Page<InventoryMovement> findByInventoryIdAndMovementType(
            Long inventoryId,
            InventoryMovementType movementType,
            Pageable pageable
    );
}
