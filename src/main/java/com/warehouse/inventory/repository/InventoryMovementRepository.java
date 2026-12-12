package com.warehouse.inventory.repository;

import com.warehouse.inventory.entity.InventoryMovement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InventoryMovementRepository
        extends JpaRepository<InventoryMovement, Long> {

    List<InventoryMovement> findAllByInventoryIdOrderByCreatedAtDesc(Long inventoryId);
}